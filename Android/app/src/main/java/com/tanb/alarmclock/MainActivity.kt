package com.tanb.alarmclock

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.tanb.alarmclock.alarm.AlarmNotifications
import com.tanb.alarmclock.alarm.AlarmScheduler
import com.tanb.alarmclock.ui.AlarmClockApp
import com.tanb.alarmclock.ui.theme.AlarmClockTheme
import com.tanb.alarmclock.util.ThemePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission.value = granted
        updateExactAlarmState()
        updateBatteryOptimizationState()
    }

    private var hasExactAlarm = mutableStateOf(true)
    private var hasNotificationPermission = mutableStateOf(true)
    private var hasBatteryOptimization = mutableStateOf(true)
    private var hasHeadsUpNotification = mutableStateOf(true)
    private var themeMode = mutableIntStateOf(ThemePreferences.MODE_SYSTEM)
    private var onResumeRefresh: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Load saved theme preference
        themeMode.intValue = ThemePreferences.getThemeMode(this)

        // Create notification channel early so user can configure it before first alarm
        AlarmNotifications.ensureChannel(this)

        checkPermissions()

        // AlarmManager drops an app's alarms when it is force-stopped or updated, so re-arm every
        // enabled alarm each time the app is opened; without this they stayed silently dead.
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { AlarmScheduler.rescheduleAll(this@MainActivity) }
                .onFailure { android.util.Log.e("MainActivity", "rescheduleAll failed", it) }
        }

        setContent {
            AlarmClockTheme(themeMode = themeMode.intValue) {
                AlarmClockApp(
                    hasExactAlarm = hasExactAlarm.value,
                    hasNotification = hasNotificationPermission.value,
                    hasBatteryOptimization = hasBatteryOptimization.value,
                    hasHeadsUpNotification = hasHeadsUpNotification.value,
                    themeMode = themeMode.intValue,
                    onThemeChange = { mode ->
                        themeMode.intValue = mode
                        ThemePreferences.setThemeMode(this@MainActivity, mode)
                    },
                    onResumeRefresh = { vm ->
                        this@MainActivity.onResumeRefresh = { vm.refreshTriggerTimesNow() }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        onResumeRefresh?.invoke()
        updateExactAlarmState()
        updateBatteryOptimizationState()
        updateHeadsUpNotificationState()
        // Deliberately no auto-launch of the exact-alarm settings screen here: returning from it
        // while the permission was still denied used to bounce the user straight back, an
        // inescapable loop. The warning card on the home screen is the user-initiated path.
    }

    private fun checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            hasNotificationPermission.value = granted
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        updateExactAlarmState()
        updateBatteryOptimizationState()
    }

    private fun updateExactAlarmState() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
            hasExactAlarm.value = alarmManager.canScheduleExactAlarms()
        } else {
            hasExactAlarm.value = true
        }
    }

    private fun updateBatteryOptimizationState() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        hasBatteryOptimization.value = pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun updateHeadsUpNotificationState() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channel = nm.getNotificationChannel(AlarmNotifications.CHANNEL_ID)
            hasHeadsUpNotification.value = channel != null && channel.importance >= NotificationManager.IMPORTANCE_HIGH
        } else {
            hasHeadsUpNotification.value = true
        }
    }

}
