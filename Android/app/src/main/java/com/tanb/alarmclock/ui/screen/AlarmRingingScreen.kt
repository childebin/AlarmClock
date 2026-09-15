package com.tanb.alarmclock.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun AlarmRingingScreen(
    alarmLabel: String,
    snoozeCount: Int = 0,
    maxSnooze: Int = 3,
    snoozeMinutes: Int = 5,
    onDismiss: () -> Unit,
    onSnooze: (minutes: Int) -> Unit
) {
    val currentTime = remember { mutableStateOf(getCurrentTimeString()) }
    var autoSnoozeSeconds by remember { mutableIntStateOf(snoozeMinutes * 60) }
    val canSnooze = snoozeCount < maxSnooze

    // Keyed on snoozeMinutes: the value arrives from the database shortly after the screen shows,
    // and the countdown has to run for the length this alarm is actually configured with.
    LaunchedEffect(snoozeMinutes, snoozeCount) {
        autoSnoozeSeconds = snoozeMinutes * 60
        while (true) {
            currentTime.value = getCurrentTimeString()
            kotlinx.coroutines.delay(1000)
            if (autoSnoozeSeconds > 0) {
                autoSnoozeSeconds--
                if (autoSnoozeSeconds <= 0) {
                    if (canSnooze) onSnooze(snoozeMinutes) else onDismiss()
                    return@LaunchedEffect
                }
            }
        }
    }

    val countdownText = "%d:%02d".format(autoSnoozeSeconds / 60, autoSnoozeSeconds % 60)

    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF1A1A2E)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.Alarm, null, Modifier.size(64.dp), tint = Color(0xFFE94560))
            Spacer(Modifier.height(16.dp))
            Text(alarmLabel.ifEmpty { "闹钟" },
                style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.8f))
            Spacer(Modifier.height(24.dp))
            Text(currentTime.value, fontSize = 72.sp, fontWeight = FontWeight.Bold, color = Color.White)

            if (snoozeCount > 0) {
                Text("已贪睡 $snoozeCount 次",
                    fontSize = 14.sp, color = Color.White.copy(alpha = 0.5f))
            }

            Spacer(Modifier.height(12.dp))
            Text("${countdownText} 后自动${if (canSnooze) "贪睡" else "关闭"}",
                fontSize = 14.sp, color = Color.White.copy(alpha = 0.4f))

            Spacer(Modifier.height(32.dp))

            // Snooze options row
            if (canSnooze) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Includes this alarm's own snooze length so the one-tap choice matches the
                    // length the countdown above is running for.
                    listOf(1, snoozeMinutes, 10, 20).distinct().sorted().forEach { mins ->
                        Button(
                            onClick = { onSnooze(mins) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.15f)
                            ),
                            modifier = Modifier.height(40.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) { Text("${mins}分", color = Color.White, fontSize = 13.sp) }
                    }
                }
                Spacer(Modifier.height(16.dp))
            } else {
                Text("已无贪睡次数", fontSize = 14.sp,
                    color = Color(0xFFFF6B6B))
                Spacer(Modifier.height(16.dp))
            }

            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE94560)),
                modifier = Modifier.height(56.dp)
            ) { Text("关闭", fontSize = 16.sp) }
        }
    }
}

private fun getCurrentTimeString(): String {
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
}
