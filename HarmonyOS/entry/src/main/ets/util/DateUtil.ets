/** 日期工具。Android 侧用的是 java.util.Calendar，这里统一用 Date。 */

export function pad2(n: number): string {
  return n < 10 ? '0' + n : '' + n;
}

/** "2025-01-01"，与 Android 的 dateKey / Room 里的 date 主键格式一致。 */
export function dateKey(d: Date): string {
  return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
}

export function isSameDay(a: Date, b: Date): boolean {
  return a.getFullYear() === b.getFullYear() &&
    a.getMonth() === b.getMonth() &&
    a.getDate() === b.getDate();
}

/** 返回新对象，不修改入参 —— Android 那边靠 Calendar.clone() 达到同样效果。 */
export function addDays(d: Date, days: number): Date {
  const r = new Date(d.getTime());
  r.setDate(r.getDate() + days);
  return r;
}

/**
 * 距离 1970-01-01 的天数。
 *
 * 走 Date.UTC 而不是把毫秒数除以 86400000：在有夏令时的时区里两者并不相等，
 * 轮班周期会在切换那天错位一天 —— 这正是 Android 侧修过的坑，这里直接绕开。
 */
export function toEpochDay(d: Date): number {
  return Math.floor(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 86400000);
}

/** 同一天内给定的 时:分:秒.000 */
export function atTimeOfDay(day: Date, hour: number, minute: number): Date {
  return new Date(day.getFullYear(), day.getMonth(), day.getDate(), hour, minute, 0, 0);
}

/** "HH:mm" */
export function formatHm(d: Date): string {
  return pad2(d.getHours()) + ':' + pad2(d.getMinutes());
}

/** "2025-01-01 08:30"，对应 Android 侧上次同步时间用的 yyyy-MM-dd HH:mm。 */
export function dateTimeKey(d: Date): string {
  return dateKey(d) + ' ' + formatHm(d);
}
