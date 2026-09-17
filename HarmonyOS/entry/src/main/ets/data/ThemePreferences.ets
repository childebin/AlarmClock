import { preferences } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';

/** 主题与同步状态，对应 Android 的 util/ThemePreferences.kt（SharedPreferences → preferences）。 */

const PREFS_NAME: string = 'alarm_settings';
const KEY_THEME: string = 'theme_mode';
const KEY_LAST_SYNC: string = 'last_holiday_sync';
const KEY_LAST_SYNC_STATUS: string = 'last_sync_status';

export const MODE_SYSTEM: number = 0;
export const MODE_LIGHT: number = 1;
export const MODE_DARK: number = 2;

let prefsPromise: Promise<preferences.Preferences> | null = null;

function getPrefs(context: common.Context): Promise<preferences.Preferences> {
  if (prefsPromise === null) {
    prefsPromise = preferences.getPreferences(context, PREFS_NAME).catch((e: Error) => {
      prefsPromise = null;
      throw e as Error;
    });
  }
  return prefsPromise;
}

/** preferences 的 get 返回联合类型，统一在这里收成具体类型，调用方不用到处断言。 */
async function getString(context: common.Context, key: string, fallback: string): Promise<string> {
  const prefs = await getPrefs(context);
  const v = await prefs.get(key, fallback);
  return typeof v === 'string' ? v : fallback;
}

async function putString(context: common.Context, key: string, value: string): Promise<void> {
  const prefs = await getPrefs(context);
  await prefs.put(key, value);
  // 不 flush 的话只改了内存副本，进程重启后丢失。
  await prefs.flush();
}

export async function getThemeMode(context: common.Context): Promise<number> {
  const prefs = await getPrefs(context);
  const v = await prefs.get(KEY_THEME, MODE_SYSTEM);
  return typeof v === 'number' ? v : MODE_SYSTEM;
}

export async function setThemeMode(context: common.Context, mode: number): Promise<void> {
  const prefs = await getPrefs(context);
  await prefs.put(KEY_THEME, mode);
  await prefs.flush();
}

export function getLastSyncTime(context: common.Context): Promise<string> {
  return getString(context, KEY_LAST_SYNC, '');
}

export function setLastSyncTime(context: common.Context, time: string): Promise<void> {
  return putString(context, KEY_LAST_SYNC, time);
}

export function getLastSyncStatus(context: common.Context): Promise<string> {
  return getString(context, KEY_LAST_SYNC_STATUS, '');
}

export function setLastSyncStatus(context: common.Context, status: string): Promise<void> {
  return putString(context, KEY_LAST_SYNC_STATUS, status);
}
