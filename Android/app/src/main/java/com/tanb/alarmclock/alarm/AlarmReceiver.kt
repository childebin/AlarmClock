package com.tanb.alarmclock.alarm

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.*

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        val alarmLabel = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: ""
        // Dismiss pre-alarm notification only
        if (intent.action == ACTION_DISMISS_PRE_ALARM) {
            AlarmNotifications.cancelPreAlarmHint(context, alarmId)
            return
        }

        // Drop a pending snooze (from the snooze hint's 取消 button)
        if (intent.action == ACTION_CANCEL_SNOOZE) {
            if (alarmId >= 0) {
                AlarmScheduler(context).cancelSnooze(alarmId)
                AlarmNotifications.cancelSnoozeHint(context, alarmId)
            }
            return
        }

        // Skip this upcoming alarm — reschedule to next occurrence without disabling
        if (intent.action == ACTION_CANCEL_UPCOMING) {
            if (alarmId >= 0) {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // skipCurrent: the occurrence this reminder announced has not rung yet, so
                        // "next from now" would re-arm the very one the user just dismissed.
                        AlarmScheduler.rescheduleAfterFiring(context, alarmId, skipCurrent = true)
                    } finally { pendingResult.finish() }
                }
            }
            AlarmNotifications.cancelPreAlarmHint(context, alarmId)
            return
        }

        val isPreAlarm = intent.getBooleanExtra(AlarmScheduler.EXTRA_PRE_ALARM, false)
        val isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_SNOOZE, false)
        val snoozeCount = intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, 0)
        val fadeIn = intent.getBooleanExtra(AlarmScheduler.EXTRA_FADE_IN, true)
        val ringtoneUri = intent.getStringExtra(AlarmScheduler.EXTRA_RINGTONE_URI) ?: ""
        val vibrate = intent.getBooleanExtra(AlarmScheduler.EXTRA_VIBRATE, true)

        if (isPreAlarm) {
            AlarmNotifications.showPreAlarm(context, alarmId, alarmLabel)
            return
        }

        // Publish the notification straight from the receiver: foreground-service notifications can
        // be deferred by the system (Android 12+), which left the shade entry and the full-screen
        // intent it carries showing up late. The service adopts this same notification below.
        AlarmNotifications.ensureChannel(context)
        // A snooze hint, if one is up, has served its purpose now that the alarm rings again.
        AlarmNotifications.cancelSnoozeHint(context, alarmId)
        // Same for the 30-minute reminder: the alarm it announced is ringing right now, so leaving
        // "将在 30 分钟后响铃" in the shade would contradict what the user is hearing.
        AlarmNotifications.cancelPreAlarmHint(context, alarmId)
        context.getSystemService(NotificationManager::class.java).notify(
            AlarmNotifications.NOTIFICATION_ID,
            AlarmNotifications.buildRinging(context, alarmId, alarmLabel, snoozeCount)
        )

        // Start alarm service
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, alarmLabel)
            putExtra(AlarmScheduler.EXTRA_SNOOZE, isSnooze)
            putExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, snoozeCount)
            putExtra(AlarmScheduler.EXTRA_FADE_IN, fadeIn)
            putExtra(AlarmScheduler.EXTRA_RINGTONE_URI, ringtoneUri)
            putExtra(AlarmScheduler.EXTRA_VIBRATE, vibrate)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }

        // Re-schedule next occurrence in background
        if (alarmId >= 0) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try { AlarmScheduler.rescheduleAfterFiring(context, alarmId) }
                finally { pendingResult.finish() }
            }
        }
    }

    companion object {
        /** Tapping the pre-alarm reminder: clear it, leave the alarm itself scheduled. */
        const val ACTION_DISMISS_PRE_ALARM = "com.tanb.alarmclock.DISMISS_PRE_ALARM"

        /** 跳过本次 on the pre-alarm reminder: skip this occurrence of the alarm. */
        const val ACTION_CANCEL_UPCOMING = "com.tanb.alarmclock.CANCEL_ALARM"

        /** Broadcast action from the snooze hint's 取消 button. */
        const val ACTION_CANCEL_SNOOZE = "com.tanb.alarmclock.CANCEL_SNOOZE"
    }
}
