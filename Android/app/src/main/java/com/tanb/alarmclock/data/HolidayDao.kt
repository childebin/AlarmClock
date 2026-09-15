package com.tanb.alarmclock.data

import androidx.room.*

@Dao
interface HolidayDao {
    @Query("SELECT * FROM holidays")
    suspend fun getAll(): List<HolidayInfo>

    @Query("SELECT * FROM holidays WHERE date = :date")
    suspend fun getByDate(date: String): HolidayInfo?

    @Query("SELECT * FROM holidays WHERE date >= :start AND date <= :end")
    suspend fun getByDateRange(start: String, end: String): List<HolidayInfo>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(holidays: List<HolidayInfo>)

    @Query("SELECT COUNT(*) FROM holidays")
    suspend fun count(): Int
}
