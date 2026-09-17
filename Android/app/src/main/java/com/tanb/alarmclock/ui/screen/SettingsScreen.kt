package com.tanb.alarmclock.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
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
import com.tanb.alarmclock.data.Alarm
import com.tanb.alarmclock.data.AlarmBackup
import com.tanb.alarmclock.data.BackupFormatException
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
    onSyncHoliday: suspend () -> Unit = {},
    onExportBackup: suspend (Uri) -> Int = { 0 },
    onReadBackup: suspend (Uri) -> List<Alarm> = { emptyList() },
    onImportAlarms: suspend (List<Alarm>, Boolean) -> Int = { _, _ -> 0 }
) {
    var syncStatus by remember { mutableStateOf(0) } // 0=idle, 1=syncing, 2=done
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var holidayCount by remember { mutableIntStateOf(-1) }
    var lastSyncTime by remember { mutableStateOf(ThemePreferences.getLastSyncTime(context)) }
    var syncDetail by remember { mutableStateOf(ThemePreferences.getLastSyncStatus(context)) }

    var backupBusy by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf("") }
    var backupIsError by remember { mutableStateOf(false) }
    /** Non-null while the import dialog is up; parsed before the dialog so its count is honest. */
    var pendingImport by remember { mutableStateOf<List<Alarm>?>(null) }

    fun showBackupMessage(text: String, isError: Boolean) {
        backupMessage = text
        backupIsError = isError
    }

    suspend fun runImport(alarms: List<Alarm>, replaceExisting: Boolean) {
        backupBusy = true
        try {
            val count = onImportAlarms(alarms, replaceExisting)
            showBackupMessage("已导入 $count 条闹钟", false)
        } catch (e: Exception) {
            android.util.Log.e("SettingsScreen", "import failed", e)
            showBackupMessage("导入失败：${e.message ?: "未知错误"}", true)
        } finally {
            backupBusy = false
        }
    }

    // Both launchers must be registered unconditionally, on every recomposition - creating them
    // inside onClick would give the system a different registration each time.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        // Null means the user backed out of the system save dialog; nothing happened.
        if (uri != null) {
            scope.launch {
                backupBusy = true
                try {
                    val count = onExportBackup(uri)
                    showBackupMessage("已导出 $count 条闹钟", false)
                } catch (e: Exception) {
                    android.util.Log.e("SettingsScreen", "export failed", e)
                    showBackupMessage("导出失败：${e.message ?: "无法写入文件"}", true)
                } finally {
                    backupBusy = false
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                backupBusy = true
                try {
                    pendingImport = onReadBackup(uri)
                } catch (e: BackupFormatException) {
                    showBackupMessage("导入失败：${e.message}", true)
                } catch (e: Exception) {
                    android.util.Log.e("SettingsScreen", "reading backup failed", e)
                    showBackupMessage("导入失败：${e.message ?: "无法读取文件"}", true)
                } finally {
                    backupBusy = false
                }
            }
        }
    }

    // Backup results clear themselves, unlike the sync status which the user may want to read twice.
    LaunchedEffect(backupMessage) {
        if (backupMessage.isNotEmpty()) {
            delay(3000)
            backupMessage = ""
        }
    }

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

            // ── Backup section ──
            Text(
                "数据备份",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
            )

            SettingRow(
                icon = Icons.Default.FileUpload,
                title = "导出闹钟",
                onClick = {
                    if (!backupBusy) exportLauncher.launch(AlarmBackup.suggestedFileName())
                }
            )
            HorizontalDivider(Modifier.padding(horizontal = 24.dp))
            SettingRow(
                icon = Icons.Default.FileDownload,
                title = "导入闹钟",
                onClick = {
                    if (!backupBusy) {
                        // Providers disagree about what a .json file is - Downloads reports
                        // octet-stream - so a strict filter would grey the file out. The real
                        // gate is AlarmBackup.decode.
                        importLauncher.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream")
                        )
                    }
                }
            )
            if (backupBusy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp))
            }
            if (backupMessage.isNotEmpty()) {
                Text(
                    backupMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (backupIsError) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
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

    // Asked only after the file has been read and validated, so the count below is the count that
    // will really be imported.
    val importCandidate = pendingImport
    if (importCandidate != null) {
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("导入闹钟") },
            text = {
                Text(
                    "文件包含 ${importCandidate.size} 条闹钟。\n" +
                        "覆盖将删除现有全部闹钟，再导入文件中的内容，无法撤销。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    scope.launch { runImport(importCandidate, false) }
                }) {
                    Text("追加")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { pendingImport = null }) {
                        Text("取消")
                    }
                    TextButton(
                        onClick = {
                            pendingImport = null
                            scope.launch { runImport(importCandidate, true) }
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("覆盖")
                    }
                }
            }
        )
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
