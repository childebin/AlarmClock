package com.tanb.alarmclock.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "holidays")
data class HolidayInfo(
    @PrimaryKey
    val date: String,          // "2025-01-01"
    val isHoliday: Boolean,    // true=休息日，false=补班日
    val name: String           // "元旦" / "春节前补班"
)
