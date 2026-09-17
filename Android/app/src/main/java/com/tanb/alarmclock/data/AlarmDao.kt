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

    /** Bulk insert used by backup import. Returns the auto-generated ids, in input order. */
    @Insert
    suspend fun insertAll(alarms: List<Alarm>): List<Long>

    @Query("DELETE FROM alarms")
    suspend fun deleteAll()

    /**
     * Swap the whole table for [alarms]. Transactional so that a crash midway through an import
     * cannot leave the user with an empty table - the delete and the insert either both happen or
     * neither does.
     */
    @Transaction
    suspend fun replaceAll(alarms: List<Alarm>) {
        deleteAll()
        insertAll(alarms)
    }
}
