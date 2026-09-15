package com.tanb.alarmclock.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tanb.alarmclock.data.HolidayRepository
import kotlinx.coroutines.*

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Sync holiday data first (needed for workday/non-workday alarms)
                HolidayRepository(context).syncIfNeeded()
                AlarmScheduler.rescheduleAll(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
