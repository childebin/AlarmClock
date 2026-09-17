import { common } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { Alarm, copyAlarm } from '../model/Alarm';
import { AlarmDao } from '../data/AlarmDao';
import { HolidayRepository } from '../data/HolidayRepository';
import { AlarmScheduler, rescheduleAfterFiring } from '../alarm/AlarmScheduler';
import { nextTriggerText, hasRepeat } from '../alarm/NextTrigger';
import { formatRepeatLabelOf } from '../alarm/RepeatLabel';

const DOMAIN: number = 0x0000;
const TAG: string = 'AlarmClock';

/**
 * 页面共享状态与全部写操作，对应 Android 的 ui/viewmodel/AlarmViewModel.kt。
 *
 * Android 用 Flow + ViewModel 自动推送变化；这里改成「算完整个列表再一次性写进 AppStorage」。
 * ArkUI 对数组内部元素的修改不会触发刷新，只有整体替换才会，所以所有变更都走 refresh()，
 * 看起来土，但比到处手动 notify 可靠。
 */

/** 列表里的一行：闹钟本体 + 两个预算好的展示文本。 */
export interface AlarmRow {
  alarm: Alarm;
  /** 「今天 07:30 (8小时后)」，关闭时为「已关闭」 */
  nextText: string;
  /** 「法定工作日」这类重复规则短标签，无重复时为空串 */
  repeatText: string;
}

export const KEY_ROWS: string = 'alarmRows';
export const KEY_THEME: string = 'themeMode';
/** 系统当前是否深色。由 EntryAbility 写入，主题选「跟随系统」时用它决定取哪套调色板。 */
export const KEY_SYSTEM_DARK: string = 'systemDark';

export class AlarmStore {
  private static ctx: common.Context | null = null;

  static setContext(context: common.Context): void {
    AlarmStore.ctx = context;
  }

  private static requireContext(): common.Context {
    if (AlarmStore.ctx === null) {
      throw new Error('AlarmStore 未初始化，请先在页面 aboutToAppear 里调用 setContext');
    }
    return AlarmStore.ctx;
  }

  /** 重新读库、重算展示文本、整体替换 AppStorage 里的数组。 */
  static async refresh(): Promise<void> {
    const ctx = AlarmStore.requireContext();
    const dao = new AlarmDao(ctx);
    const repo = new HolidayRepository(ctx);
    const alarms = await dao.getAll();
    const now = new Date();
    const rows: AlarmRow[] = [];
    for (let i = 0; i < alarms.length; i++) {
      const alarm = alarms[i];
      rows.push({
        alarm: alarm,
        nextText: await nextTriggerText(alarm, repo, now),
        repeatText: hasRepeat(alarm) ? formatRepeatLabelOf(alarm) : ''
      });
    }
    AppStorage.setOrCreate(KEY_ROWS, rows);
  }

  /**
   * 保存。同一条记录在编辑期间可能已被删除，此时 update 影响 0 行，
   * 改为插入而不是把用户的编辑丢掉 —— 与 Android 的处理一致。
   */
  static async save(alarm: Alarm): Promise<void> {
    const ctx = AlarmStore.requireContext();
    const dao = new AlarmDao(ctx);
    const scheduler = new AlarmScheduler(ctx);
    let id = alarm.id;
    if (id === 0) {
      id = await dao.insert(alarm);
    } else {
      const changed = await dao.update(alarm);
      if (changed === 0) {
        id = await dao.insert(alarm);
      }
    }
    const saved = await dao.getById(id);
    if (saved !== null) {
      // schedule() 自己会先清旧的再排新的，这里不用再 cancel 一次
      await AlarmStore.trySchedule(scheduler, saved);
    }
    await AlarmStore.refresh();
  }

  static async remove(alarm: Alarm): Promise<void> {
    const ctx = AlarmStore.requireContext();
    await AlarmStore.tryCancel(new AlarmScheduler(ctx), alarm);
    await new AlarmDao(ctx).delete(alarm.id);
    await AlarmStore.refresh();
  }

  static async toggle(alarm: Alarm): Promise<void> {
    const ctx = AlarmStore.requireContext();
    const dao = new AlarmDao(ctx);
    const updated = copyAlarm(alarm, { enabled: !alarm.enabled });
    await dao.update(updated);
    // schedule() 对关闭状态也会走一遍 cancel，所以分支只剩「排」和「不排」
    if (updated.enabled) {
      await AlarmStore.trySchedule(new AlarmScheduler(ctx), updated);
    } else {
      await AlarmStore.tryCancel(new AlarmScheduler(ctx), updated);
    }
    await AlarmStore.refresh();
  }

  static async toggleAll(enable: boolean): Promise<void> {
    const ctx = AlarmStore.requireContext();
    const dao = new AlarmDao(ctx);
    const scheduler = new AlarmScheduler(ctx);
    const all = await dao.getAll();
    for (let i = 0; i < all.length; i++) {
      const alarm = all[i];
      if (alarm.enabled === enable) {
        continue;
      }
      const updated = copyAlarm(alarm, { enabled: enable });
      await dao.update(updated);
      if (enable) {
        await AlarmStore.trySchedule(scheduler, updated);
      } else {
        await AlarmStore.tryCancel(scheduler, updated);
      }
    }
    await AlarmStore.refresh();
  }

  /**
   * 排提醒失败不能连累存盘。
   *
   * 数据库才是这条闹钟的真相，注册失败只是「这次没排上」—— 下次启动的
   * rescheduleAll 会补。反过来，如果让异常冒出去，用户点保存会发现页面卡在原处、
   * 刚改的内容全没了，而真正的原因（系统拒绝提醒）根本看不见。
   */
  private static async trySchedule(scheduler: AlarmScheduler, alarm: Alarm): Promise<void> {
    try {
      await scheduler.schedule(alarm);
    } catch (e) {
      hilog.error(DOMAIN, TAG, 'schedule alarm %{public}d failed: %{public}s',
        alarm.id, (e as Error).message);
    }
  }

  private static async tryCancel(scheduler: AlarmScheduler, alarm: Alarm): Promise<void> {
    try {
      await scheduler.cancel(alarm);
    } catch (e) {
      hilog.error(DOMAIN, TAG, 'cancel alarm %{public}d failed: %{public}s',
        alarm.id, (e as Error).message);
    }
  }

  static async getById(id: number): Promise<Alarm | null> {
    return new AlarmDao(AlarmStore.requireContext()).getById(id);
  }

  /**
   * 某个提醒被处理之后重排下一次。由 EntryAbility 在收到提醒跳转时调用。
   * 与 Android 的 AlarmReceiver → rescheduleAfterFiring 对应。
   */
  static async onReminderHandled(alarmId: number): Promise<void> {
    await rescheduleAfterFiring(AlarmStore.requireContext(), alarmId);
    await AlarmStore.refresh();
  }
}
