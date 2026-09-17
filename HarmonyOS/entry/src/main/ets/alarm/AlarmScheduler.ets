// reminderAgentManager 没有并进任何 Kit，只能按模块名直接引。
import reminderAgentManager from '@ohos.reminderAgentManager';
import { common } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { Alarm, copyAlarm } from '../model/Alarm';
import { parseConfig, isActive, MODE_NO, TYPE_DAY_OF_WEEK, RepeatCondition } from '../model/RepeatConfig';
import { HolidayRepository } from '../data/HolidayRepository';
import { AlarmDao } from '../data/AlarmDao';
import { nextTriggerTime, hasRepeat } from './NextTrigger';

/**
 * 提醒的注册与重排，对应 Android 的 alarm/AlarmScheduler.kt。
 *
 * 机制与 Android 完全不同，这是移植里最需要小心的一层：
 * Android 用 AlarmManager + PendingIntent，身份由 request code 决定，可以随手 cancel；
 * 鸿蒙用 reminderAgentManager，publishReminder 返回系统分配的 reminderId，
 * 这个 id 只能通过 getAllValidReminders() 反查。
 *
 * 因此这里的选择是：把 ReminderRequest.notificationId 当作身份标识 ——
 * 第 k 次响铃是 alarm.id + k * OCCURRENCE_SLOT_STRIDE，预提醒则再加 PRE_ALARM_ID_OFFSET。
 * 好处是不用往数据库里存 reminderId，系统里有什么就是什么，不存在对不上的陈旧记录。
 */

/** 预提醒的 notificationId 偏移。Android 那边是 PendingIntent 的 request code 偏移。 */
export const PRE_ALARM_ID_OFFSET: number = 1000000;

/**
 * 同一条闹钟相邻两次响铃之间的 notificationId 间距。
 *
 * Android 每次只挂一个 AlarmManager 闹钟，响的时候由 BroadcastReceiver 续下一个；
 * 鸿蒙这边提醒交给系统托管，应用只有在用户点通知时才会被拉起，光靠「响过再排」
 * 会漏 —— 用户不去点，这条闹钟就再也不会响了。所以这里一次性把后面几次都排上，
 * 并在应用每次启动时由 rescheduleAll 整体续期。
 */
const OCCURRENCE_SLOT_STRIDE: number = 1000;

/**
 * 非固定星期规则一次性预排的次数。取 5 是个折中：够撑过用户不打开应用的一段时间，
 * 又不会因为系统对单应用提醒条数的限制而挤掉别的闹钟。
 */
const MAX_OCCURRENCES: number = 5;

/** 预提醒提前量：30 分钟，与 Android 一致。 */
export const PRE_ALARM_LEAD_MS: number = 30 * 60 * 1000;

/** 与 Android 的 MAX_SNOOZE_COUNT 一致。 */
export const MAX_SNOOZE_COUNT: number = 3;

/** 贪睡间隔的系统下限是 30 秒。 */
const MIN_SNOOZE_SECONDS: number = 30;

/** 单次响铃时长（秒）。 */
const RING_DURATION_SECONDS: number = 60;

const PKG_NAME: string = 'com.tanb.alarmclock';
const ABILITY_NAME: string = 'EntryAbility';

const DOMAIN: number = 0x0000;
const TAG: string = 'AlarmClock';

/**
 * 闹钟提醒的语音播报、跳转参数。
 * wantAgent 只能带 Record<string, Object>，值统一用 string 传，读的时候再转回来。
 */
export interface ReminderParams {
  alarmId: string;
  pre: string;
}

/**
 * 把星期位掩码转成 daysOfWeek 用的 1..7（周一到周日）。
 * 位掩码的 bit 0..6 是周日..周六，所以周日的 bit 0 要映射成 7。
 */
function maskToDaysOfWeek(mask: number): number[] {
  const days: number[] = [];
  for (let bit = 0; bit <= 6; bit++) {
    if (((mask >> bit) & 1) === 1) {
      days.push(bit === 0 ? 7 : bit);
    }
  }
  return days;
}

/** 单条 DAY_OF_WEEK 条件贡献的星期集合：YES 取原位，NO 取补集。 */
function conditionDays(cond: RepeatCondition): number[] {
  const mask = cond.mode === MODE_NO ? (~cond.param) & 0x7F : cond.param & 0x7F;
  return maskToDaysOfWeek(mask);
}

function intersect(a: number[], b: number[]): number[] {
  return a.filter((d: number) => b.indexOf(d) >= 0);
}

function union(a: number[], b: number[]): number[] {
  const out = a.slice();
  for (let i = 0; i < b.length; i++) {
    if (out.indexOf(b[i]) < 0) {
      out.push(b[i]);
    }
  }
  return out;
}

/**
 * 如果这条闹钟的规则本质上就是「每周固定星期几」，返回那几天的集合（1..7）。
 * 返回空数组表示规则依赖节假日 / 调休 / 轮班，只能一天一天算。
 *
 * 有这个判断是因为 reminderAgentManager 对固定周期是原生支持的：
 * 「每天」「周一到周五」这类闹钟交给系统去重复，应用被杀掉也照常响，
 * 不必依赖「响过之后重新排下一次」这条链。节假日相关的规则没有等价能力，只能走链式。
 */
export function fixedWeekdays(alarm: Alarm): number[] {
  if (alarm.repeatConfig.trim() !== '' && isActive(parseConfig(alarm.repeatConfig))) {
    const cfg = parseConfig(alarm.repeatConfig);
    const isAnd = cfg.andOr === 'AND';
    let acc: number[] | null = null;
    for (let i = 0; i < cfg.conditions.length; i++) {
      const cond = cfg.conditions[i];
      if (cond.type !== TYPE_DAY_OF_WEEK) {
        // 只要掺进一个节假日类条件，整体就不再是固定星期
        return [];
      }
      if (cond.mode === 'IGNORE') {
        continue;
      }
      const days = conditionDays(cond);
      if (acc === null) {
        acc = days;
      } else if (isAnd) {
        acc = intersect(acc, days);
      } else {
        acc = union(acc, days);
      }
    }
    return acc === null ? [] : acc;
  }

  // 旧格式：低 7 位是星期掩码，128 及以上都是节假日类的标志位
  if (alarm.repeatDays > 0 && alarm.repeatDays < 128) {
    return maskToDaysOfWeek(alarm.repeatDays & 0x7F);
  }
  return [];
}

export class AlarmScheduler {
  private context: common.Context;
  private repo: HolidayRepository;

  constructor(context: common.Context) {
    this.context = context;
    this.repo = new HolidayRepository(context);
  }

  /** 系统里现存的提醒里，找出 notificationId 对应的 reminderId。 */
  private async findReminderId(notificationId: number): Promise<number> {
    try {
      const all = await reminderAgentManager.getAllValidReminders();
      for (let i = 0; i < all.length; i++) {
        const item = all[i];
        const nid = item.reminderReq.notificationId;
        if (nid !== undefined && nid === notificationId) {
          return item.reminderId;
        }
      }
    } catch (e) {
      // 查不到按「本来就没排」处理，取消静默跳过。
      // 但这条日志要留着：这里一旦持续失败，取消就全部失效，提醒会越堆越多。
      hilog.warn(DOMAIN, TAG, 'getAllValidReminders failed: %{public}s', (e as Error).message);
    }
    return -1;
  }

  private async cancelByNotificationId(notificationId: number): Promise<void> {
    const id = await this.findReminderId(notificationId);
    if (id >= 0) {
      try {
        await reminderAgentManager.cancelReminder(id);
      } catch (e) {
        // 系统里已经没有这条提醒了（比如刚响过被自动清理），忽略
      }
    }
  }

  private wantAgentFor(alarmId: number, pre: boolean): reminderAgentManager.WantAgent {
    const params: Record<string, Object> = {
      'alarmId': '' + alarmId,
      'pre': pre ? 'true' : 'false'
    };
    return { pkgName: PKG_NAME, abilityName: ABILITY_NAME, parameters: params };
  }

  /** 第 slot 次响铃的 notificationId。 */
  private occurrenceId(alarmId: number, slot: number): number {
    return alarmId + slot * OCCURRENCE_SLOT_STRIDE;
  }

  /**
   * 排下一次响铃。固定星期的规则交给系统按周重复；
   * 其余规则一次排上 MAX_OCCURRENCES 次（不能重复的只排一次），
   * 免得用户不点通知时这条闹钟响过一回就断了。
   */
  async schedule(alarm: Alarm): Promise<void> {
    // 先清后排，关闭的也要清 —— 关掉开关时正是靠这一步撤掉已排的提醒
    await this.cancel(alarm);
    if (!alarm.enabled) {
      return;
    }

    const weekdays = fixedWeekdays(alarm);
    if (weekdays.length > 0) {
      await this.publishWeekly(alarm, weekdays);
    } else {
      const count = hasRepeat(alarm) ? MAX_OCCURRENCES : 1;
      let from = new Date();
      for (let slot = 0; slot < count; slot++) {
        const trigger = await nextTriggerTime(alarm, this.repo, from);
        await this.publishOnce(alarm, trigger, this.occurrenceId(alarm.id, slot));
        // 下一次从这一次往后找，nextTriggerTime 对同一时刻会顺延一天，
        // 所以逐次串下去正好是连续的响铃时刻，不会排出两个一样的。
        from = trigger;
      }
    }
    await this.schedulePreAlarm(alarm);
  }

  private snoozeSecondsOf(alarm: Alarm): number {
    return Math.max(MIN_SNOOZE_SECONDS, alarm.snoozeMinutes * 60);
  }

  private titleOf(alarm: Alarm): string {
    return alarm.label.trim() === '' ? '闹钟' : alarm.label;
  }

  /** 一次性提醒：算好确切时刻交给系统，不带任何系统级的重复。 */
  private async publishOnce(alarm: Alarm, trigger: Date, notificationId: number): Promise<number> {
    const request: reminderAgentManager.ReminderRequestCalendar = {
      reminderType: reminderAgentManager.ReminderType.REMINDER_TYPE_CALENDAR,
      dateTime: {
        year: trigger.getFullYear(),
        month: trigger.getMonth() + 1,
        day: trigger.getDate(),
        hour: trigger.getHours(),
        minute: trigger.getMinutes(),
        second: 0
      },
      title: this.titleOf(alarm),
      content: '该起床了',
      expiredContent: '闹钟已过期',
      snoozeContent: '贪睡中',
      notificationId: notificationId,
      ringDuration: RING_DURATION_SECONDS,
      snoozeTimes: MAX_SNOOZE_COUNT,
      timeInterval: this.snoozeSecondsOf(alarm),
      actionButton: [
        { title: '关闭', type: reminderAgentManager.ActionButtonType.ACTION_BUTTON_TYPE_CLOSE },
        { title: '贪睡', type: reminderAgentManager.ActionButtonType.ACTION_BUTTON_TYPE_SNOOZE }
      ],
      wantAgent: this.wantAgentFor(alarm.id, false)
    };
    return reminderAgentManager.publishReminder(request);
  }

  /** 固定星期：交给系统按周重复，应用不在也能响。 */
  private async publishWeekly(alarm: Alarm, weekdays: number[]): Promise<number> {
    const request: reminderAgentManager.ReminderRequestAlarm = {
      reminderType: reminderAgentManager.ReminderType.REMINDER_TYPE_ALARM,
      hour: alarm.hour,
      minute: alarm.minute,
      daysOfWeek: weekdays,
      title: this.titleOf(alarm),
      content: '该起床了',
      expiredContent: '闹钟已过期',
      snoozeContent: '贪睡中',
      notificationId: alarm.id,
      ringDuration: RING_DURATION_SECONDS,
      snoozeTimes: MAX_SNOOZE_COUNT,
      timeInterval: this.snoozeSecondsOf(alarm),
      actionButton: [
        { title: '关闭', type: reminderAgentManager.ActionButtonType.ACTION_BUTTON_TYPE_CLOSE },
        { title: '贪睡', type: reminderAgentManager.ActionButtonType.ACTION_BUTTON_TYPE_SNOOZE }
      ],
      wantAgent: this.wantAgentFor(alarm.id, false)
    };
    return reminderAgentManager.publishReminder(request);
  }

  /**
   * 预提醒：提前 30 分钟通知一次。
   * 一次性闹钟没有「提前」可言，而且旧版本可能留下过预提醒，所以要主动清掉。
   */
  async schedulePreAlarm(alarm: Alarm): Promise<void> {
    const preNotificationId = alarm.id + PRE_ALARM_ID_OFFSET;
    if (!alarm.enabled || !hasRepeat(alarm)) {
      await this.cancelByNotificationId(preNotificationId);
      return;
    }
    const trigger = await nextTriggerTime(alarm, this.repo, new Date());
    const preTime = new Date(trigger.getTime() - PRE_ALARM_LEAD_MS);
    if (preTime.getTime() <= Date.now()) {
      await this.cancelByNotificationId(preNotificationId);
      return;
    }
    await this.cancelByNotificationId(preNotificationId);

    const request: reminderAgentManager.ReminderRequestCalendar = {
      reminderType: reminderAgentManager.ReminderType.REMINDER_TYPE_CALENDAR,
      dateTime: {
        year: preTime.getFullYear(),
        month: preTime.getMonth() + 1,
        day: preTime.getDate(),
        hour: preTime.getHours(),
        minute: preTime.getMinutes(),
        second: 0
      },
      title: this.titleOf(alarm) + ' 即将响铃',
      content: '30 分钟后响铃',
      expiredContent: '已过期',
      notificationId: preNotificationId,
      // 预提醒只是一条通知，不需要铃声和贪睡
      ringDuration: 0,
      snoozeTimes: 0,
      actionButton: [
        { title: '知道了', type: reminderAgentManager.ActionButtonType.ACTION_BUTTON_TYPE_CLOSE }
      ],
      wantAgent: this.wantAgentFor(alarm.id, true)
    };
    await reminderAgentManager.publishReminder(request);
  }

  /** 取消这条闹钟的一切：所有预排的响铃、预提醒。贪睡由系统提醒自己管理，随主提醒一起消失。 */
  async cancel(alarm: Alarm): Promise<void> {
    for (let slot = 0; slot < MAX_OCCURRENCES; slot++) {
      await this.cancelByNotificationId(this.occurrenceId(alarm.id, slot));
    }
    await this.cancelByNotificationId(alarm.id + PRE_ALARM_ID_OFFSET);
  }
}

// ───────────────────────── 应用侧入口 ─────────────────────────

/**
 * 响过之后重排下一次，对应 Android 的 AlarmScheduler.rescheduleAfterFiring。
 * 触发时机有三个：提醒被点击拉起应用、应用内监听到提醒状态变化、应用启动时的全量重排。
 */
export async function rescheduleAfterFiring(context: common.Context, alarmId: number): Promise<void> {
  const dao = new AlarmDao(context);
  const alarm = await dao.getById(alarmId);
  if (alarm === null) {
    return;
  }
  const scheduler = new AlarmScheduler(context);
  if (alarm.deleteAfterRing) {
    // 「响后删除」的闹钟，系统提醒已经消失，这里只把记录清掉
    await scheduler.cancel(alarm);
    await dao.delete(alarm.id);
    return;
  }
  if (hasRepeat(alarm)) {
    await scheduler.schedule(alarm);
  } else {
    await dao.update(copyAlarm(alarm, { enabled: false }));
    await scheduler.cancel(alarm);
  }
}

/**
 * 全量重排所有启用的闹钟，对应 Android 的 rescheduleAll。
 *
 * Android 需要在启动时重排是因为 AlarmManager 会在应用被强停 / 覆盖安装后丢弃闹钟；
 * 鸿蒙这边提醒由系统托管，正常情况下不会丢，但「一次性提醒响过之后没能续上」
 * 会留下空缺，所以启动时对一遍账仍然必要。操作是幂等的。
 */
export async function rescheduleAll(context: common.Context): Promise<void> {
  const dao = new AlarmDao(context);
  const all = await dao.getAll();
  const scheduler = new AlarmScheduler(context);
  for (let i = 0; i < all.length; i++) {
    if (all[i].enabled) {
      // 单条排不上不该拖垮其余的：某台设备拒绝提醒（配额、权限、签名）时，
      // 其余闹钟仍然要排上，失败的那条单独记日志。
      try {
        await scheduler.schedule(all[i]);
      } catch (e) {
        hilog.error(DOMAIN, TAG, 'schedule alarm %{public}d failed: %{public}s',
          all[i].id, (e as Error).message);
      }
    }
  }
}
