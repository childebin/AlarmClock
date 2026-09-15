package com.tanb.alarmclock.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "alarms")
data class Alarm(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    val label: String = "",
    val repeatDays: Int = 0,
    val ringtoneUri: String = "",
    val snoozeMinutes: Int = 5,
    val vibrate: Boolean = true,
    val fadeIn: Boolean = true,
    val repeatOffset: Int = 0,  // N for 非工作日前N天 / 工作日第N天
    val repeatConfig: String = "",  // JSON: multi-condition repeat config (empty = use legacy repeatDays)
    val deleteAfterRing: Boolean = false  // Delete alarm after it rings
)
