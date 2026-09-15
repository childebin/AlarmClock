package com.tanb.alarmclock.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    fun getAll(): Flow<List<Alarm>>

    @Query("SELECT * FROM alarms ORDER BY hour, minute")
    suspend fun getAllOnce(): List<Alarm>

    @Insert
    suspend fun insert(alarm: Alarm): Long

    /** Returns the number of rows changed - 0 when the alarm no longer exists. */
    @Update
    suspend fun update(alarm: Alarm): Int

    @Delete
    suspend fun delete(alarm: Alarm)

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun getById(id: Long): Alarm?
}
