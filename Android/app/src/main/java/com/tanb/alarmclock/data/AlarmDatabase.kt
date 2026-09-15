package com.tanb.alarmclock.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [Alarm::class, HolidayInfo::class], version = 7, exportSchema = true)
abstract class AlarmDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun holidayDao(): HolidayDao

    companion object {
        @Volatile
        private var INSTANCE: AlarmDatabase? = null

        fun getInstance(context: Context): AlarmDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AlarmDatabase::class.java,
                    "alarmclock.db"
                )
                    // No migration exists for schema 1..6 (their definitions were never kept), so an
                    // install coming from an older build would otherwise die on launch with
                    // "A migration from N to 7 was required but not found". Rebuilding the file is the
                    // lesser evil: the holiday table is re-synced from the network, only alarms are lost.
                    // From now on app/schemas is committed, so any further bump can ship a real
                    // Migration instead of falling back to this.
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
