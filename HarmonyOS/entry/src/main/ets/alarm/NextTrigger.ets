import { Alarm } from '../model/Alarm';
import { RepeatCondition, RepeatConfig, parseConfig, isActive, MODE_IGNORE, MODE_NO,
  TYPE_WORKDAY, TYPE_HOLIDAY, TYPE_LAST_REST, TYPE_BEFORE_REST, TYPE_NTH_WORKDAY,
  TYPE_DAY_OF_WEEK, TYPE_SHIFT } from '../model/RepeatConfig';
import { HolidayRepository, REPEAT_WORKDAY, REPEAT_NON_WORKDAY, REPEAT_BEFORE_REST,
  REPEAT_NTH_WORKDAY, REPEAT_SHIFT, REPEAT_WORKDAY_NOT_BEFORE,
  shiftWorkDays, shiftRestDays } from '../data/HolidayRepository';
import { addDays, atTimeOfDay, formatHm, isSameDay } from '../util/DateUtil';

/**
 * 「下一次什么时候响」的全部计算，对应 Android 的 AlarmScheduler.kt 里的时间计算部分。
 *
 * 这部分与平台无关，是移植后最该被信任的一层：只要这里和 Android 结果一致，
 * 两端的响铃时刻就会一致，剩下的差异只在「怎么把时间交给系统」。
 */

const MAX_ATTEMPTS_WITH_HOLIDAY: number = 60;
const MAX_ATTEMPTS_WEEKDAY_ONLY: number = 8;

/**
 * 这条闹钟到底算不算「重复」。空条件列表会被序列化成 {"andOr":"AND","conditions":[]}，
 * 是个非空字符串，所以不能只看 repeatConfig 是否为空 —— 一次性的闹钟会被误判成重复，
 * 进而每天重新排一次。Android 侧踩过这个坑，两边必须同步。
 */
export function hasRepeat(alarm: Alarm): boolean {
  return alarm.repeatDays !== 0 ||
    (alarm.repeatConfig.trim() !== '' && isActive(parseConfig(alarm.repeatConfig)));
}

/** 星期位掩码的 bit 0..6 依次是周日..周六，与 JS getDay() 天然对齐。 */
function isDayEnabled(repeatDays: number, dayOfWeek: number): boolean {
  if (dayOfWeek < 0 || dayOfWeek > 6) {
    return false;
  }
  return ((repeatDays >> dayOfWeek) & 1) === 1;
}

async function evaluateCondition(cond: RepeatCondition, date: Date,
  repo: HolidayRepository): Promise<boolean> {
  let match = true;
  switch (cond.type) {
    case TYPE_WORKDAY:
      match = await repo.isWorkday(date);
      break;
    case TYPE_HOLIDAY:
      match = !(await repo.isWorkday(date));
      break;
    case TYPE_LAST_REST:
      match = await repo.isLastRestDay(date);
      break;
    case TYPE_BEFORE_REST:
      match = await repo.isBeforeRestDay(date, Math.max(1, cond.param));
      break;
    case TYPE_NTH_WORKDAY:
      match = await repo.isNthWorkday(date, Math.max(1, cond.param));
      break;
    case TYPE_DAY_OF_WEEK:
      if (cond.param === 0) {
        match = true;
      } else {
        match = isDayEnabled(cond.param, date.getDay());
      }
      break;
    case TYPE_SHIFT: {
      const wd = shiftWorkDays(cond.param);
      const rd = shiftRestDays(cond.param);
      match = repo.isShiftWorkday(date, wd, rd);
      break;
    }
    default:
      match = true;
      break;
  }
  return cond.mode === MODE_NO ? !match : match;
}

/** 一次性的闹钟：今天这个点还没到就今天，过了就明天。 */
function nextOneShot(alarm: Alarm, now: Date): Date {
  let trigger = atTimeOfDay(now, alarm.hour, alarm.minute);
  if (trigger.getTime() <= now.getTime()) {
    trigger = atTimeOfDay(addDays(now, 1), alarm.hour, alarm.minute);
  }
  return trigger;
}

/** 多条件重复：从今天/明天起逐天试，直到某天的条件组合成立。 */
async function nextByConditions(alarm: Alarm, now: Date,
  repo: HolidayRepository): Promise<Date> {
  const config: RepeatConfig = parseConfig(alarm.repeatConfig);
  const conditions: RepeatCondition[] = [];
  for (let i = 0; i < config.conditions.length; i++) {
    if (config.conditions[i].mode !== MODE_IGNORE) {
      conditions.push(config.conditions[i]);
    }
  }
  if (conditions.length === 0) {
    return nextOneShot(alarm, now);
  }

  let trigger = atTimeOfDay(now, alarm.hour, alarm.minute);
  if (trigger.getTime() <= now.getTime()) {
    trigger = atTimeOfDay(addDays(now, 1), alarm.hour, alarm.minute);
  }

  const isAnd = config.andOr === 'AND';
  for (let attempts = 0; attempts < MAX_ATTEMPTS_WITH_HOLIDAY; attempts++) {
    let matched = true;
    if (isAnd) {
      for (let i = 0; i < conditions.length; i++) {
        if (!(await evaluateCondition(conditions[i], trigger, repo))) {
          matched = false;
          break;
        }
      }
    } else {
      matched = false;
      for (let i = 0; i < conditions.length; i++) {
        if (await evaluateCondition(conditions[i], trigger, repo)) {
          matched = true;
          break;
        }
      }
    }
    if (matched) {
      break;
    }
    trigger = atTimeOfDay(addDays(trigger, 1), alarm.hour, alarm.minute);
  }
  return trigger;
}

/** 旧的单标志位重复逻辑，保留以兼容历史数据。 */
async function nextByBitmask(alarm: Alarm, now: Date, repo: HolidayRepository): Promise<Date> {
  let trigger = atTimeOfDay(now, alarm.hour, alarm.minute);
  if (trigger.getTime() <= now.getTime()) {
    trigger = atTimeOfDay(addDays(now, 1), alarm.hour, alarm.minute);
  }

  if (alarm.repeatDays === 0) {
    return trigger;
  }

  const isWorkdayType = (alarm.repeatDays & REPEAT_WORKDAY) !== 0;
  const isNonWorkdayType = (alarm.repeatDays & REPEAT_NON_WORKDAY) !== 0;
  const isBeforeRest = (alarm.repeatDays & REPEAT_BEFORE_REST) !== 0;
  const isNthWorkday = (alarm.repeatDays & REPEAT_NTH_WORKDAY) !== 0;
  const isShiftType = (alarm.repeatDays & REPEAT_SHIFT) !== 0;
  const isWorkdayNotBefore = (alarm.repeatDays & REPEAT_WORKDAY_NOT_BEFORE) !== 0;
  const hasDayMask = (alarm.repeatDays & 0x7F) !== 0;
  const offset = alarm.repeatOffset > 0 ? alarm.repeatOffset : 1;

  const needsHoliday = isWorkdayType || isNonWorkdayType || isBeforeRest ||
    isNthWorkday || isShiftType || isWorkdayNotBefore;
  const maxAttempts = needsHoliday ? MAX_ATTEMPTS_WITH_HOLIDAY : MAX_ATTEMPTS_WEEKDAY_ONLY;

  for (let attempts = 0; attempts < maxAttempts; attempts++) {
    let matches = true;
    if (isWorkdayType) {
      matches = await repo.isWorkday(trigger);
    } else if (isNonWorkdayType) {
      matches = !(await repo.isWorkday(trigger));
    } else if (isBeforeRest) {
      matches = await repo.isBeforeRestDay(trigger, offset);
    } else if (isNthWorkday) {
      matches = await repo.isNthWorkday(trigger, offset);
    } else if (isShiftType) {
      matches = repo.isShiftWorkday(trigger, shiftWorkDays(offset), shiftRestDays(offset));
    } else if (isWorkdayNotBefore) {
      matches = await repo.isWorkdayNotBeforeRest(trigger);
    } else if (hasDayMask) {
      matches = isDayEnabled(alarm.repeatDays, trigger.getDay());
    }
    if (matches) {
      break;
    }
    trigger = atTimeOfDay(addDays(trigger, 1), alarm.hour, alarm.minute);
  }
  return trigger;
}

/** 入口：有生效的多条件配置就走新逻辑，否则退回位掩码。 */
export async function nextTriggerTime(alarm: Alarm, repo: HolidayRepository,
  now: Date): Promise<Date> {
  if (alarm.repeatConfig.trim() !== '' && isActive(parseConfig(alarm.repeatConfig))) {
    return nextByConditions(alarm, now, repo);
  }
  return nextByBitmask(alarm, now, repo);
}

/** 主页列表上那行「今天 07:30 (8小时后)」。 */
export async function nextTriggerText(alarm: Alarm, repo: HolidayRepository,
  now: Date): Promise<string> {
  if (!alarm.enabled) {
    return '已关闭';
  }
  const trigger = await nextTriggerTime(alarm, repo, now);
  const diffMs = trigger.getTime() - now.getTime();
  const diffMin = Math.trunc(diffMs / 60000);
  const diffHours = Math.trunc(diffMin / 60);
  const timeStr = formatHm(trigger);

  if (diffMs <= 0) {
    return timeStr;
  }
  if (diffMin < 1) {
    return '即将响铃';
  }
  if (diffHours < 1) {
    return diffMin + '分钟后';
  }
  if (isSameDay(trigger, now)) {
    return '今天 ' + timeStr + ' (' + diffHours + '小时后)';
  }
  if (isSameDay(trigger, addDays(now, 1))) {
    return '明天 ' + timeStr;
  }
  if (isSameDay(trigger, addDays(now, 2))) {
    return '后天 ' + timeStr;
  }
  if (Math.trunc(diffHours / 24) <= 7) {
    const dayNames: string[] = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];
    return dayNames[trigger.getDay()] + ' ' + timeStr;
  }
  return (trigger.getMonth() + 1) + '月' + trigger.getDate() + '日 ' + timeStr;
}
