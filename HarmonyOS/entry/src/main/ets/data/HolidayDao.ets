import { relationalStore } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';
import { getStore } from './AlarmDatabase';
import { HolidayInfo } from '../model/Alarm';

/** 节假日表读写，对应 Android 的 data/HolidayDao.kt。 */
export class HolidayDao {
  private context: common.Context;

  constructor(context: common.Context) {
    this.context = context;
  }

  private async collect(rs: relationalStore.ResultSet): Promise<HolidayInfo[]> {
    const list: HolidayInfo[] = [];
    try {
      while (rs.goToNextRow()) {
        list.push({
          date: rs.getString(rs.getColumnIndex('date')),
          isHoliday: rs.getLong(rs.getColumnIndex('isHoliday')) !== 0,
          name: rs.getString(rs.getColumnIndex('name'))
        });
      }
    } finally {
      rs.close();
    }
    return list;
  }

  async getAll(): Promise<HolidayInfo[]> {
    const store = await getStore(this.context);
    const rs = await store.querySql('SELECT * FROM holidays');
    return this.collect(rs);
  }

  async getByDate(date: string): Promise<HolidayInfo | null> {
    const store = await getStore(this.context);
    const rs = await store.querySql('SELECT * FROM holidays WHERE date = ?', [date]);
    try {
      if (rs.goToNextRow()) {
        return {
          date: rs.getString(rs.getColumnIndex('date')),
          isHoliday: rs.getLong(rs.getColumnIndex('isHoliday')) !== 0,
          name: rs.getString(rs.getColumnIndex('name'))
        };
      }
      return null;
    } finally {
      rs.close();
    }
  }

  async getByDateRange(start: string, end: string): Promise<HolidayInfo[]> {
    const store = await getStore(this.context);
    const rs = await store.querySql(
      'SELECT * FROM holidays WHERE date >= ? AND date <= ?', [start, end]);
    return this.collect(rs);
  }

  /** 对应 Room 的 @Insert(onConflict = REPLACE)：同一天重复同步时覆盖而不是报错。 */
  async insertAll(holidays: HolidayInfo[]): Promise<void> {
    if (holidays.length === 0) {
      return;
    }
    const store = await getStore(this.context);
    const buckets: relationalStore.ValuesBucket[] = [];
    for (let i = 0; i < holidays.length; i++) {
      const h = holidays[i];
      buckets.push({ 'date': h.date, 'isHoliday': h.isHoliday ? 1 : 0, 'name': h.name });
    }
    await store.batchInsertWithConflictResolution('holidays', buckets,
      relationalStore.ConflictResolution.ON_CONFLICT_REPLACE);
  }

  async count(): Promise<number> {
    const store = await getStore(this.context);
    const rs = await store.querySql('SELECT COUNT(*) AS c FROM holidays');
    try {
      if (rs.goToNextRow()) {
        return rs.getLong(rs.getColumnIndex('c'));
      }
      return 0;
    } finally {
      rs.close();
    }
  }
}
