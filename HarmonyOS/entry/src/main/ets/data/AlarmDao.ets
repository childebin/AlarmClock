import { relationalStore } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';
import { getStore } from './AlarmDatabase';
import { Alarm } from '../model/Alarm';

/**
 * 闹钟表读写，对应 Android 的 data/AlarmDao.kt。
 * Room 的注解在这里换成手写 SQL，语句与原 @Query 完全一致。
 */

function rowToAlarm(rs: relationalStore.ResultSet): Alarm {
  return {
    id: rs.getLong(rs.getColumnIndex('id')),
    hour: rs.getLong(rs.getColumnIndex('hour')),
    minute: rs.getLong(rs.getColumnIndex('minute')),
    // SQLite 没有布尔类型，Room 也是按 0/1 存 INTEGER，这里对称地转回来。
    enabled: rs.getLong(rs.getColumnIndex('enabled')) !== 0,
    label: rs.getString(rs.getColumnIndex('label')),
    repeatDays: rs.getLong(rs.getColumnIndex('repeatDays')),
    ringtoneUri: rs.getString(rs.getColumnIndex('ringtoneUri')),
    snoozeMinutes: rs.getLong(rs.getColumnIndex('snoozeMinutes')),
    vibrate: rs.getLong(rs.getColumnIndex('vibrate')) !== 0,
    fadeIn: rs.getLong(rs.getColumnIndex('fadeIn')) !== 0,
    repeatOffset: rs.getLong(rs.getColumnIndex('repeatOffset')),
    repeatConfig: rs.getString(rs.getColumnIndex('repeatConfig')),
    deleteAfterRing: rs.getLong(rs.getColumnIndex('deleteAfterRing')) !== 0
  };
}

function toBucket(alarm: Alarm): relationalStore.ValuesBucket {
  const bucket: relationalStore.ValuesBucket = {
    'hour': alarm.hour,
    'minute': alarm.minute,
    'enabled': alarm.enabled ? 1 : 0,
    'label': alarm.label,
    'repeatDays': alarm.repeatDays,
    'ringtoneUri': alarm.ringtoneUri,
    'snoozeMinutes': alarm.snoozeMinutes,
    'vibrate': alarm.vibrate ? 1 : 0,
    'fadeIn': alarm.fadeIn ? 1 : 0,
    'repeatOffset': alarm.repeatOffset,
    'repeatConfig': alarm.repeatConfig,
    'deleteAfterRing': alarm.deleteAfterRing ? 1 : 0
  };
  return bucket;
}

async function collectAll(rs: relationalStore.ResultSet): Promise<Alarm[]> {
  const list: Alarm[] = [];
  try {
    while (rs.goToNextRow()) {
      list.push(rowToAlarm(rs));
    }
  } finally {
    rs.close();
  }
  return list;
}

export class AlarmDao {
  private context: common.Context;

  constructor(context: common.Context) {
    this.context = context;
  }

  /** 按时间排序，与 Android 的 ORDER BY hour, minute 一致。 */
  async getAll(): Promise<Alarm[]> {
    const store = await getStore(this.context);
    const rs = await store.querySql('SELECT * FROM alarms ORDER BY hour, minute');
    return collectAll(rs);
  }

  /** 返回自增主键；失败时返回 -1。 */
  async insert(alarm: Alarm): Promise<number> {
    const store = await getStore(this.context);
    return store.insert('alarms', toBucket(alarm));
  }

  /** 返回受影响行数，0 表示这条记录已经不存在了 —— 编辑页据此决定改插还是改更新。 */
  async update(alarm: Alarm): Promise<number> {
    const store = await getStore(this.context);
    const predicates = new relationalStore.RdbPredicates('alarms');
    predicates.equalTo('id', alarm.id);
    return store.update(toBucket(alarm), predicates);
  }

  async delete(id: number): Promise<void> {
    const store = await getStore(this.context);
    const predicates = new relationalStore.RdbPredicates('alarms');
    predicates.equalTo('id', id);
    await store.delete(predicates);
  }

  async getById(id: number): Promise<Alarm | null> {
    const store = await getStore(this.context);
    const rs = await store.querySql('SELECT * FROM alarms WHERE id = ?', [id]);
    try {
      if (rs.goToNextRow()) {
        return rowToAlarm(rs);
      }
      return null;
    } finally {
      rs.close();
    }
  }
}
