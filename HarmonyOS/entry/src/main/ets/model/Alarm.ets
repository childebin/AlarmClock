/**
 * 一条闹钟记录，对应 Android 侧的 data/Alarm.kt（Room 实体 alarms 表）。
 *
 * 与 Android 的差异：Android 用 PendingIntent 的 request code（= id）做身份标识，
 * 鸿蒙侧改为把 notificationId 设为 id，用 getValidReminders() 反查 reminderId。
 * 表结构本身与 Android 完全一致，多出的字段只影响本地建表语句。
 */
export interface Alarm {
  id: number;
  hour: number;
  minute: number;
  enabled: boolean;
  label: string;
  repeatDays: number;
  ringtoneUri: string;
  snoozeMinutes: number;
  vibrate: boolean;
  fadeIn: boolean;
  /** 非工作日前 N 天 / 工作日第 N 天 的 N，或打包后的轮班参数 */
  repeatOffset: number;
  /** JSON：多条件重复配置，空串表示沿用旧的 repeatDays 位掩码 */
  repeatConfig: string;
  /** 响完这一次后自动删除 */
  deleteAfterRing: boolean;
}

/** 新建闹钟的默认值，等价于 Alarm.kt 里各字段的默认参数。 */
export function newAlarm(hour: number, minute: number): Alarm {
  return {
    id: 0,
    hour: hour,
    minute: minute,
    enabled: true,
    label: '',
    repeatDays: 0,
    ringtoneUri: '',
    snoozeMinutes: 5,
    vibrate: true,
    fadeIn: true,
    repeatOffset: 0,
    repeatConfig: '',
    deleteAfterRing: false
  };
}

/** copyAlarm 的补丁参数。不用 TS 的 Partial<>，避免踩 ArkTS 对工具类型的限制。 */
export interface AlarmPatch {
  id?: number;
  hour?: number;
  minute?: number;
  enabled?: boolean;
  label?: string;
  repeatDays?: number;
  ringtoneUri?: string;
  snoozeMinutes?: number;
  vibrate?: boolean;
  fadeIn?: boolean;
  repeatOffset?: number;
  repeatConfig?: string;
  deleteAfterRing?: boolean;
}

/**
 * 浅拷贝。Android 用 `alarm.copy(enabled = ...)`，ArkTS 没有 data class，
 * 用显式拷贝替代 —— 漏字段会让编辑页静默丢数据，所以这里一次性写全。
 */
export function copyAlarm(a: Alarm, changes: AlarmPatch): Alarm {
  return {
    id: changes.id !== undefined ? changes.id : a.id,
    hour: changes.hour !== undefined ? changes.hour : a.hour,
    minute: changes.minute !== undefined ? changes.minute : a.minute,
    enabled: changes.enabled !== undefined ? changes.enabled : a.enabled,
    label: changes.label !== undefined ? changes.label : a.label,
    repeatDays: changes.repeatDays !== undefined ? changes.repeatDays : a.repeatDays,
    ringtoneUri: changes.ringtoneUri !== undefined ? changes.ringtoneUri : a.ringtoneUri,
    snoozeMinutes: changes.snoozeMinutes !== undefined ? changes.snoozeMinutes : a.snoozeMinutes,
    vibrate: changes.vibrate !== undefined ? changes.vibrate : a.vibrate,
    fadeIn: changes.fadeIn !== undefined ? changes.fadeIn : a.fadeIn,
    repeatOffset: changes.repeatOffset !== undefined ? changes.repeatOffset : a.repeatOffset,
    repeatConfig: changes.repeatConfig !== undefined ? changes.repeatConfig : a.repeatConfig,
    deleteAfterRing: changes.deleteAfterRing !== undefined ? changes.deleteAfterRing : a.deleteAfterRing
  };
}

/** 节假日 / 调休记录，对应 data/HolidayInfo.kt。 */
export interface HolidayInfo {
  /** "2025-01-01" */
  date: string;
  /** true = 休息日，false = 补班日 */
  isHoliday: boolean;
  /** "元旦" / "春节前补班" */
  name: string;
}
