package com.tanb.alarmclock.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsSuggest
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tanb.alarmclock.data.HolidayRepository
import com.tanb.alarmclock.util.ThemePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    currentThemeMode: Int,
    onThemeChange: (Int) -> Unit,
    onToggleAll: (Boolean) -> Unit = {},
    onSyncHoliday: suspend () -> Unit = {}
) {
    var syncStatus by remember { mutableStateOf(0) } // 0=idle, 1=syncing, 2=done
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var holidayCount by remember { mutableIntStateOf(-1) }
    var lastSyncTime by remember { mutableStateOf(ThemePreferences.getLastSyncTime(context)) }
    var syncDetail by remember { mutableStateOf(ThemePreferences.getLastSyncStatus(context)) }

    // Load holiday stats on screen open
    LaunchedEffect(syncStatus) {
        if (syncStatus == 0 || syncStatus == 2) {
            withContext(Dispatchers.IO) {
                holidayCount = HolidayRepository(context).getCurrentYearCount()
                lastSyncTime = ThemePreferences.getLastSyncTime(context)
                syncDetail = ThemePreferences.getLastSyncStatus(context)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
        ) {
            // ── Theme section ──
            Text(
                "主题设置",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
            )

            ThemeOption(
                icon = Icons.Default.SettingsSuggest,
                title = "跟随系统",
                selected = currentThemeMode == ThemePreferences.MODE_SYSTEM,
                onClick = { onThemeChange(ThemePreferences.MODE_SYSTEM) }
            )
            HorizontalDivider(Modifier.padding(horizontal = 24.dp))

            ThemeOption(
                icon = Icons.Default.LightMode,
                title = "浅色模式",
                selected = currentThemeMode == ThemePreferences.MODE_LIGHT,
                onClick = { onThemeChange(ThemePreferences.MODE_LIGHT) }
            )
            HorizontalDivider(Modifier.padding(horizontal = 24.dp))

            ThemeOption(
                icon = Icons.Default.DarkMode,
                title = "深色模式",
                selected = currentThemeMode == ThemePreferences.MODE_DARK,
                onClick = { onThemeChange(ThemePreferences.MODE_DARK) }
            )

            Spacer(Modifier.height(16.dp))

            // ── Alarm control ──
            Text(
                "闹钟管理",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
            )

            SettingRow(
                icon = Icons.Default.Alarm,
                title = "全部开启",
                onClick = { onToggleAll(true) }
            )
            HorizontalDivider(Modifier.padding(horizontal = 24.dp))
            SettingRow(
                icon = Icons.Default.AlarmOff,
                title = "全部关闭",
                onClick = { onToggleAll(false) }
            )

            HorizontalDivider(Modifier.padding(horizontal = 24.dp))
            when (syncStatus) {
                1 -> {
                    SettingRow(icon = Icons.Default.Refresh, title = "正在同步...", onClick = {})
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
                }
                2 -> {
                    SettingRow(icon = Icons.Default.Refresh, title = "同步完成 ✓", onClick = {})
                }
                else -> {
                    SettingRow(
                        icon = Icons.Default.Refresh,
                        title = "更新节假日数据",
                        onClick = {
                            scope.launch {
                                syncStatus = 1
                                try {
                                    onSyncHoliday()
                                } catch (e: Exception) {
                                    // Without this the row stayed on "正在同步..." forever and the
                                    // uncaught exception could take the process down.
                                    android.util.Log.e("SettingsScreen", "holiday sync failed", e)
                                } finally {
                                    delay(600)
                                    syncStatus = 2
                                    delay(1500)
                                    syncStatus = 0
                                }
                            }
                        }
                    )
                }
            }

            // Holiday data info
            if (holidayCount >= 0) {
                val info = if (lastSyncTime.isNotEmpty()) "上次: $lastSyncTime" else "未同步"
                Text(
                    "已同步 $holidayCount 条 · $info",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
                if (syncDetail.isNotEmpty()) {
                    Text(
                        syncDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (syncDetail.startsWith("失败")) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 0.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ── About section ──
            Text(
                "关于",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
            )

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Info, null, Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("AlarmClock", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "版本 1.0 · 闹钟 App",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ThemeOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
        RadioButton(selected = selected, onClick = onClick)
    }
}
