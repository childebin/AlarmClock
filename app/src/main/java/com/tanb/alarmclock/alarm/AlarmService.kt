package com.tanb.alarmclock.alarm

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.tanb.alarmclock.data.AlarmDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmService : Service() {

    private lateinit var soundManager: AlarmSoundManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AlarmNotifications.ensureChannel(this)
        soundManager = AlarmSoundManager(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || intent?.action == ACTION_SNOOZE) {
            if (intent.action == ACTION_SNOOZE) {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                val snoozeCount = intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, 0)
                // Minutes picked on the ringing screen for this snooze only; 0 = use the alarm's own.
                val minutes = intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_MINUTES, 0)
                if (alarmId >= 0) {
                    // Scheduled off a service scope on purpose: the caller finishes its activity
                    // right away, and a lifecycle-bound coroutine would be cancelled mid-flight.
                    CoroutineScope(Dispatchers.IO).launch {
                        val alarm = AlarmDatabase.getInstance(this@AlarmService)
                            .alarmDao().getById(alarmId)
                        alarm?.let {
                            val toSnooze = if (minutes > 0) it.copy(snoozeMinutes = minutes) else it
                            AlarmScheduler(this@AlarmService).scheduleSnooze(toSnooze, snoozeCount + 1)
                        }
                    }
                }
            }
            soundManager.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val alarmId = intent?.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1) ?: -1
        val alarmLabel = intent?.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: ""
        val snoozeCount = intent?.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, 0) ?: 0
        val fadeIn = intent?.getBooleanExtra(AlarmScheduler.EXTRA_FADE_IN, true) ?: true
        val ringtoneUri = intent?.getStringExtra(AlarmScheduler.EXTRA_RINGTONE_URI) ?: ""
        val vibrate = intent?.getBooleanExtra(AlarmScheduler.EXTRA_VIBRATE, true) ?: true

        // The receiver already posted this notification; adopting the same id keeps the shade entry
        // the user may already be looking at instead of swapping it for a second one.
        startForeground(
            AlarmNotifications.NOTIFICATION_ID,
            AlarmNotifications.buildRinging(this, alarmId, alarmLabel, snoozeCount)
        )
        soundManager.start(ringtoneUriStr = ringtoneUri, vibrate = vibrate, fadeIn = fadeIn)

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        soundManager.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.tanb.alarmclock.STOP_ALARM"
        const val ACTION_SNOOZE = "com.tanb.alarmclock.SNOOZE_ALARM"
    }
}
