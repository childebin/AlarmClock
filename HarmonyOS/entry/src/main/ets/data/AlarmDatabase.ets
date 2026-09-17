import { relationalStore } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';

/**
 * 数据库初始化，对应 Android 的 data/AlarmDatabase.kt。
 *
 * 建表语句逐字照搬 Room 导出的 schema v7（Android/app/schemas/.../7.json），
 * 列名、类型、NOT NULL 都保持一致 —— 这样两边的字段含义可以直接对照，
 * 以后要把数据从一端迁到另一端也不用转换。
 */

export const DB_VERSION: number = 7;
const STORE_NAME: string = 'alarmclock.db';

const CREATE_ALARMS: string =
  'CREATE TABLE IF NOT EXISTS `alarms` (' +
  '`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ' +
  '`hour` INTEGER NOT NULL, ' +
  '`minute` INTEGER NOT NULL, ' +
  '`enabled` INTEGER NOT NULL, ' +
  '`label` TEXT NOT NULL, ' +
  '`repeatDays` INTEGER NOT NULL, ' +
  '`ringtoneUri` TEXT NOT NULL, ' +
  '`snoozeMinutes` INTEGER NOT NULL, ' +
  '`vibrate` INTEGER NOT NULL, ' +
  '`fadeIn` INTEGER NOT NULL, ' +
  '`repeatOffset` INTEGER NOT NULL, ' +
  '`repeatConfig` TEXT NOT NULL, ' +
  '`deleteAfterRing` INTEGER NOT NULL)';

const CREATE_HOLIDAYS: string =
  'CREATE TABLE IF NOT EXISTS `holidays` (' +
  '`date` TEXT PRIMARY KEY NOT NULL, ' +
  '`isHoliday` INTEGER NOT NULL, ' +
  '`name` TEXT NOT NULL)';

const STORE_CONFIG: relationalStore.StoreConfig = {
  name: STORE_NAME,
  securityLevel: relationalStore.SecurityLevel.S1
};

let storePromise: Promise<relationalStore.RdbStore> | null = null;

/**
 * 全局单例。Android 那边用 synchronized 双重检查，这里靠 Promise 缓存达到同样效果：
 * 并发调用拿到的是同一个 Promise，底层只会 open 一次。
 */
export function getStore(context: common.Context): Promise<relationalStore.RdbStore> {
  if (storePromise === null) {
    storePromise = openStore(context).catch((e: Error) => {
      // 打开失败不能把失败的 Promise 永久缓存下来，否则后面每次调用都直接失败。
      storePromise = null;
      throw e as Error;
    });
  }
  return storePromise;
}

async function openStore(context: common.Context): Promise<relationalStore.RdbStore> {
  const store = await relationalStore.getRdbStore(context, STORE_CONFIG);
  if (store.version === 0) {
    await createSchema(store);
    store.version = DB_VERSION;
  } else if (store.version < DB_VERSION) {
    // 与 Android 侧同样的取舍：历史版本的建表语句没有留存，写不出可信的迁移，
    // 只能重建文件。节假日表会从网络重新同步，丢的只有闹钟。
    await dropSchema(store);
    await createSchema(store);
    store.version = DB_VERSION;
  }
  return store;
}

async function createSchema(store: relationalStore.RdbStore): Promise<void> {
  await store.executeSql(CREATE_ALARMS);
  await store.executeSql(CREATE_HOLIDAYS);
}

async function dropSchema(store: relationalStore.RdbStore): Promise<void> {
  await store.executeSql('DROP TABLE IF EXISTS `alarms`');
  await store.executeSql('DROP TABLE IF EXISTS `holidays`');
}
