import { http } from '@kit.NetworkKit';
import { common } from '@kit.AbilityKit';
import { HolidayDao } from './HolidayDao';
import { HolidayInfo } from '../model/Alarm';
import { addDays, dateKey, toEpochDay } from '../util/DateUtil';

/**
 * 节假日 / 调休数据源与全部「是不是工作日」判断，对应 Android 的 data/HolidayRepository.kt。
 *
 * 这一层不依赖 UI 框架，是整个应用里最该逐行对照 Android 实现的部分：
 * 一条闹钟哪天该响，全由这里的几个谓词决定。
 */

interface HolidayCnDay {
  date?: string;
  isOffDay?: boolean;
  name?: string;
}

interface HolidayCnRoot {
  days?: HolidayCnDay[];
}

interface ApisboEntry {
  date?: string;
  name?: string;
  type?: string;
}

interface ApisboRoot {
  code?: number;
  data?: ApisboEntry[];
}

/** 同步结果，供设置页展示。Android 侧是 List<String> 日志行。 */
export interface SyncResult {
  logs: string[];
  total: number;
}

export const REPEAT_WORKDAY: number = 128;              // bit 7:  工作日
export const REPEAT_NON_WORKDAY: number = 256;          // bit 8:  非工作日
export const REPEAT_BEFORE_REST: number = 512;          // bit 9:  非工作日前 N 天
export const REPEAT_NTH_WORKDAY: number = 1024;         // bit 10: 工作日第 N 天
export const REPEAT_SHIFT: number = 2048;               // bit 11: 轮班制
export const REPEAT_WORKDAY_NOT_BEFORE: number = 4096;  // bit 12: 工作日(不含节前一天)

/** 把轮班模式打进 repeatOffset：workDays * 16 + restDays */
export function packShift(workDays: number, restDays: number): number {
  return workDays * 16 + restDays;
}

export function shiftWorkDays(offset: number): number {
  return Math.trunc(offset / 16);
}

export function shiftRestDays(offset: number): number {
  return offset % 16;
}

/** 2024-01-01 的 epoch day，轮班周期的固定参照点，与 Android 保持同一天。 */
const SHIFT_EPOCH_DAY: number = toEpochDay(new Date(2024, 0, 1));

/**
 * 所有实例共享的节假日缓存。Android 用 @Volatile static 达到同样效果：
 * 一处同步完成后，别处的判断立刻能看到新数据。
 */
let holidayCache: Map<string, boolean> | null = null;

export class HolidayRepository {
  private context: common.Context;
  private dao: HolidayDao;

  constructor(context: common.Context) {
    this.context = context;
    this.dao = new HolidayDao(context);
  }

  /** 应用启动时调用：今年或明年的数据缺任何一份就重新同步。 */
  async syncIfNeeded(): Promise<void> {
    const currentYear = new Date().getFullYear();
    const hasCurrent = (await this.dao.getByDate(currentYear + '-01-01')) !== null;
    const hasNext = (await this.dao.getByDate((currentYear + 1) + '-01-01')) !== null;
    if (hasCurrent && hasNext) {
      return;
    }
    await this.sync();
  }

  /** 拉取今年与明年的数据，返回逐条可读的结果说明。 */
  async sync(): Promise<SyncResult> {
    const logs: string[] = [];
    const currentYear = new Date().getFullYear();
    const years: number[] = [currentYear, currentYear + 1];
    for (let i = 0; i < years.length; i++) {
      const yearLogs = await this.fetchYear(years[i]);
      for (let j = 0; j < yearLogs.length; j++) {
        logs.push(yearLogs[j]);
      }
    }
    const total = await this.dao.count();
    logs.push('数据库共 ' + total + ' 条记录');
    return { logs: logs, total: total };
  }

  private async fetchYear(year: number): Promise<string[]> {
    const logs: string[] = [];
    // 主源：holiday-cn，走 jsDelivr CDN
    const primaryUrl = 'https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/' + year + '.json';
    const primary = await this.tryFetch(primaryUrl, (s: string) => this.parseHolidayCn(s, year));
    logs.push('CDN' + year + ': ' + primary);
    if (!primary.startsWith('成功')) {
      const fallbackUrl = 'https://api.apisbo.com/holidays/year/' + year;
      const fallback = await this.tryFetch(fallbackUrl, (s: string) => this.parseApisbo(s, year));
      logs.push('apisbo' + year + ': ' + fallback);
    }
    return logs;
  }

  /** 拉取并解析，返回一句简短结果说明（如 “成功 解析 23 条”）。 */
  private async tryFetch(url: string, parser: (body: string) => Promise<number>): Promise<string> {
    const request = http.createHttp();
    try {
      const response = await request.request(url, {
        method: http.RequestMethod.GET,
        header: {
          'User-Agent': 'Mozilla/5.0 (HarmonyOS)',
          'Accept': 'application/json'
        },
        connectTimeout: 10000,
        readTimeout: 10000,
        expectDataType: http.HttpDataType.STRING,
        usingCache: false
      });
      if (response.responseCode !== 200) {
        return 'HTTP ' + response.responseCode;
      }
      const body = response.result as string;
      const count = await parser(body);
      return count < 0 ? '解析失败' : ('成功 解析 ' + count + ' 条');
    } catch (e) {
      const err = e as Error;
      return '请求异常(' + (err.message !== undefined ? err.message : '') + ')';
    } finally {
      // 不 destroy 会一直占着连接，多次同步后句柄泄漏。
      request.destroy();
    }
  }

  /** holiday-cn 格式：{ days: [{ date, isOffDay, name }] }，返回写入条数，失败 -1。 */
  private async parseHolidayCn(jsonStr: string, year: number): Promise<number> {
    const root = JSON.parse(jsonStr) as HolidayCnRoot;
    const days = root.days;
    if (days === undefined || days === null || days.length === 0) {
      return -1;
    }
    const holidays: HolidayInfo[] = [];
    for (let i = 0; i < days.length; i++) {
      const entry = days[i];
      const date = entry.date;
      if (date === undefined || date === null) {
        continue;
      }
      holidays.push({
        date: date,
        isHoliday: entry.isOffDay === true,
        name: entry.name !== undefined && entry.name !== null ? entry.name : ''
      });
    }
    await this.dao.insertAll(holidays);
    holidayCache = null;
    return holidays.length;
  }

  /** apisbo 格式：{ code, data: [{ date, name, type }] }，返回写入条数，失败 -1。 */
  private async parseApisbo(jsonStr: string, year: number): Promise<number> {
    const root = JSON.parse(jsonStr) as ApisboRoot;
    const code = root.code;
    if (code !== undefined && code !== 0) {
      return -1;
    }
    const data = root.data;
    if (data === undefined || data === null || data.length === 0) {
      return -1;
    }
    const holidays: HolidayInfo[] = [];
    for (let i = 0; i < data.length; i++) {
      const entry = data[i];
      const date = entry.date;
      if (date === undefined || date === null) {
        continue;
      }
      holidays.push({
        date: date,
        isHoliday: entry.type === 'holiday',
        name: entry.name !== undefined && entry.name !== null ? entry.name : ''
      });
    }
    await this.dao.insertAll(holidays);
    holidayCache = null;
    return holidays.length;
  }

  /** 有调休数据就以数据为准，否则退回「周末不上班」的常识判断。 */
  async isWorkday(date: Date): Promise<boolean> {
    const cached = await this.getCachedHoliday(dateKey(date));
    if (cached !== null) {
      return !cached;
    }
    const dow = date.getDay();
    return dow !== 0 && dow !== 6;
  }

  /** 首次使用时把整表读进内存，之后全部走缓存。 */
  private async getCachedHoliday(key: string): Promise<boolean | null> {
    if (holidayCache !== null) {
      const hit = holidayCache.get(key);
      return hit !== undefined ? hit : null;
    }
    const rows = await this.dao.getAll();
    const cache = new Map<string, boolean>();
    for (let i = 0; i < rows.length; i++) {
      cache.set(rows[i].date, rows[i].isHoliday);
    }
    holidayCache = cache;
    const v = cache.get(key);
    return v !== undefined ? v : null;
  }

  /**
   * 判断 date 是否为「非工作日前 N 天」的工作日。
   *   N=1：休息日前的最后一个工作日（比如周末前的周五）
   *   N=2：休息日前两天（比如周六休、则算周四）
   */
  async isBeforeRestDay(date: Date, n: number): Promise<boolean> {
    if (!(await this.isWorkday(date))) {
      return false;
    }
    let checkDay = date;
    for (let i = 1; i <= n; i++) {
      checkDay = addDays(checkDay, 1);
      if (!(await this.isWorkday(checkDay))) {
        return true;
      }
    }
    return false;
  }

  /**
   * 判断 date 是否为一段休息的最后一天：当天不上班、次日上班。
   * 覆盖普通周日、调休打乱后的周末、以及法定假日的最后一天。
   */
  async isLastRestDay(date: Date): Promise<boolean> {
    if (await this.isWorkday(date)) {
      return false;
    }
    return await this.isWorkday(addDays(date, 1));
  }

  /**
   * 判断 date 是否为休息之后连续第 N 个工作日。
   *   N=1：节后第一天上班（比如周一，或假后首个工作日）
   *   N=2：第二个工作日
   */
  async isNthWorkday(date: Date, n: number): Promise<boolean> {
    if (!(await this.isWorkday(date))) {
      return false;
    }
    if (n <= 0) {
      return false;
    }
    let checkDay = date;
    for (let i = 1; i < n; i++) {
      checkDay = addDays(checkDay, -1);
      if (!(await this.isWorkday(checkDay))) {
        return false;
      }
    }
    // 再往前一天必须是非工作日，否则这不算是「假期之后」
    checkDay = addDays(checkDay, -1);
    return !(await this.isWorkday(checkDay));
  }

  /**
   * 判断 date 是否落在轮班周期的上班段（上 N 休 M）。
   *
   * 天数用 epoch day 算而不是拿毫秒数除 86400000：有夏令时的时区里两者不等，
   * 周期会在切换那天错位 —— 这正是 Android 侧踩过的坑。
   * 未选轮班预设时 workDays/restDays 都是 0，没有周期可除，直接判否。
   */
  isShiftWorkday(date: Date, workDays: number, restDays: number): boolean {
    if (workDays <= 0 || restDays <= 0) {
      return false;
    }
    const cycle = workDays + restDays;
    const epochDay = toEpochDay(date) - SHIFT_EPOCH_DAY;
    const raw = epochDay % cycle;
    const dayInCycle = raw < 0 ? raw + cycle : raw;
    return dayInCycle < workDays;
  }

  /** 工作日，且不是休息日的前一天。用于「每天上班，但节前那天不去」这类规则。 */
  async isWorkdayNotBeforeRest(date: Date): Promise<boolean> {
    return (await this.isWorkday(date)) && !(await this.isBeforeRestDay(date, 1));
  }
}
