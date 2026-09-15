package com.tanb.alarmclock.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.tanb.alarmclock.alarm.AlarmScheduler
import com.tanb.alarmclock.alarm.AlarmService
import com.tanb.alarmclock.data.AlarmDatabase
import com.tanb.alarmclock.ui.screen.AlarmRingingScreen
import com.tanb.alarmclock.ui.theme.AlarmClockTheme
import kotlinx.coroutines.launch

class AlarmRingingActivity : ComponentActivity() {
    // Compose state: the activity is reused through onNewIntent when a second alarm fires while this
    // one is up, so the screen has to follow the fields rather than read the launch intent once.
    private var alarmId by mutableLongStateOf(-1L)
    private var alarmLabel by mutableStateOf("")
    private var snoozeCount by mutableIntStateOf(0)
    private var snoozeMinutes by mutableIntStateOf(5)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true); setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        readIntent(intent)

        // Back = dismiss. Without this the activity just finished and the service kept ringing.
        // Registered on the dispatcher rather than overriding onBackPressed(): targetSdk 35 has
        // predictive back on by default, which bypasses the deprecated override.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = dismissAlarm()
        })

        setContent {
            AlarmClockTheme {
                AlarmRingingScreen(
                    alarmLabel = alarmLabel,
                    snoozeCount = snoozeCount,
                    maxSnooze = AlarmScheduler.MAX_SNOOZE_COUNT,
                    snoozeMinutes = snoozeMinutes,
                    onDismiss = { dismissAlarm() },
                    onSnooze = { minutes -> snoozeAlarm(minutes) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent?) {
        alarmId = intent?.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1) ?: -1
        alarmLabel = intent?.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: ""
        snoozeCount = intent?.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, 0) ?: 0
        // The alarm's own snooze length; the screen defaults to 5 until this lands.
        val id = alarmId
        if (id >= 0) {
            lifecycleScope.launch {
                AlarmDatabase.getInstance(this@AlarmRingingActivity)
                    .alarmDao().getById(id)
                    ?.let { if (it.id == alarmId) snoozeMinutes = it.snoozeMinutes }
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            snoozeAlarm(snoozeMinutes)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun dismissAlarm() {
        stopAlarmService()
        finish()
    }

    /**
     * The snooze is scheduled by the service, not here: finishing the activity cancels
     * lifecycleScope, so doing the database read and the scheduling locally meant the alarm
     * sometimes never came back.
     */
    private fun snoozeAlarm(minutes: Int) {
        startService(
            Intent(this, AlarmService::class.java).apply {
                action = AlarmService.ACTION_SNOOZE
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                putExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, snoozeCount)
                putExtra(AlarmScheduler.EXTRA_SNOOZE_MINUTES, minutes)
            }
        )
        finish()
    }

    private fun stopAlarmService() {
        val intent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_STOP
        }
        startService(intent)
    }
}
