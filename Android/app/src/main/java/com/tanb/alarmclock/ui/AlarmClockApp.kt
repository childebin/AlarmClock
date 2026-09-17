package com.tanb.alarmclock.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tanb.alarmclock.data.HolidayRepository
import com.tanb.alarmclock.util.ThemePreferences
import com.tanb.alarmclock.ui.screen.AddEditAlarmScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.tanb.alarmclock.ui.screen.HomeScreen
import com.tanb.alarmclock.ui.screen.SettingsScreen
import com.tanb.alarmclock.ui.viewmodel.AlarmViewModel

sealed class Screen {
    object Home : Screen()
    data class AddEdit(val alarmId: Long?) : Screen()
    object Settings : Screen()
}

/** Lets the navigation stack survive rotation / process death instead of snapping back to Home. */
private val ScreenSaver = Saver<Screen, String>(
    save = { screen ->
        when (screen) {
            is Screen.Home -> "home"
            is Screen.Settings -> "settings"
            is Screen.AddEdit -> "addedit:${screen.alarmId ?: -1L}"
        }
    },
    restore = { value ->
        when {
            value == "settings" -> Screen.Settings
            value.startsWith("addedit:") -> {
                val id = value.removePrefix("addedit:").toLongOrNull() ?: -1L
                Screen.AddEdit(if (id >= 0) id else null)
            }
            else -> Screen.Home
        }
    }
)

@Composable
fun AlarmClockApp(
    hasExactAlarm: Boolean = true,
    hasNotification: Boolean = true,
    hasBatteryOptimization: Boolean = true,
    hasHeadsUpNotification: Boolean = true,
    themeMode: Int = 0,
    onThemeChange: (Int) -> Unit = {},
    onResumeRefresh: (AlarmViewModel) -> Unit = {}
) {
    var currentScreen by rememberSaveable(stateSaver = ScreenSaver) {
        mutableStateOf<Screen>(Screen.Home)
    }
    val context = LocalContext.current
    val alarmViewModel: AlarmViewModel = viewModel()

    // Notify MainActivity about the ViewModel instance for onResume refresh
    LaunchedEffect(alarmViewModel) { onResumeRefresh(alarmViewModel) }

    // Sync holiday data on startup
    LaunchedEffect(Unit) {
        HolidayRepository(context).syncIfNeeded()
    }

    // Handle system back button
    BackHandler(enabled = currentScreen !is Screen.Home) {
        currentScreen = Screen.Home
    }

    when (val screen = currentScreen) {
        is Screen.Home -> HomeScreen(
            onAddAlarm = { currentScreen = Screen.AddEdit(null) },
            onEditAlarm = { currentScreen = Screen.AddEdit(it) },
            onOpenSettings = { currentScreen = Screen.Settings },
            hasExactAlarm = hasExactAlarm,
            hasNotification = hasNotification,
            hasBatteryOptimization = hasBatteryOptimization,
            hasHeadsUpNotification = hasHeadsUpNotification
        )
        is Screen.AddEdit -> AddEditAlarmScreen(
            alarmId = screen.alarmId,
            onBack = { currentScreen = Screen.Home }
        )
        is Screen.Settings -> SettingsScreen(
            onBack = { currentScreen = Screen.Home },
            currentThemeMode = themeMode,
            onThemeChange = onThemeChange,
            onToggleAll = { enable -> alarmViewModel.toggleAll(enable) },
            onSyncHoliday = {
                val logs = HolidayRepository(context).sync()
                val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
                ThemePreferences.setLastSyncTime(context, now)
                ThemePreferences.setLastSyncStatus(context, logs.joinToString("\n"))
                alarmViewModel.refreshTriggerTimesNow()
            },
            onExportBackup = { uri -> alarmViewModel.exportBackup(uri) },
            onReadBackup = { uri -> alarmViewModel.readBackup(uri) },
            onImportAlarms = { alarms, replace ->
                alarmViewModel.importAlarms(alarms, replace)
            }
        )
    }
}
