package com.tanb.alarmclock.ui.screen

import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.util.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tanb.alarmclock.data.Alarm
import com.tanb.alarmclock.data.HolidayRepository
import com.tanb.alarmclock.data.RepeatConfig
import com.tanb.alarmclock.data.RepeatCondition
import com.tanb.alarmclock.data.RepeatConfigSerializer
import com.tanb.alarmclock.ui.viewmodel.AlarmViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

// ── Repeat type model ──

/**
 * Translate a legacy [Alarm.repeatDays] bitmask into the condition list the dialog edits, so an
 * alarm created before the multi-condition editor existed opens pre-filled instead of blank.
 * Mirrors the branch order of the legacy scheduler so the meaning is preserved exactly.
 */
private fun legacyRepeatToConditions(repeatDays: Int, repeatOffset: Int): List<RepeatCondition> = when {
    repeatDays == 0 -> emptyList()
    (repeatDays and HolidayRepository.REPEAT_WORKDAY) != 0 ->
        listOf(RepeatCondition("WORKDAY", "YES"))
    (repeatDays and HolidayRepository.REPEAT_NON_WORKDAY) != 0 ->
        listOf(RepeatCondition("HOLIDAY", "YES"))
    (repeatDays and HolidayRepository.REPEAT_BEFORE_REST) != 0 ->
        listOf(RepeatCondition("BEFORE_REST", "YES", repeatOffset.coerceAtLeast(1)))
    (repeatDays and HolidayRepository.REPEAT_NTH_WORKDAY) != 0 ->
        listOf(RepeatCondition("NTH_WORKDAY", "YES", repeatOffset.coerceAtLeast(1)))
    (repeatDays and HolidayRepository.REPEAT_SHIFT) != 0 -> {
        val offset = if (repeatOffset >= 16) repeatOffset else HolidayRepository.packShift(5, 2)
        listOf(RepeatCondition("SHIFT", "YES", offset))
    }
    (repeatDays and HolidayRepository.REPEAT_WORKDAY_NOT_BEFORE) != 0 -> listOf(
        RepeatCondition("WORKDAY", "YES"),
        RepeatCondition("BEFORE_REST", "NO", 1)
    )
    else -> listOf(RepeatCondition("DAY_OF_WEEK", "YES", repeatDays and 0x7F))
}

/** Starting parameter for a freshly picked condition type - 0 would be meaningless for most. */
private fun defaultParamFor(type: String): Int = when (type) {
    "BEFORE_REST", "NTH_WORKDAY" -> 1
    "SHIFT" -> HolidayRepository.packShift(1, 1)
    // 0 and 0x7F both mean "every day" to the engine; 0x7F keeps the day chips visibly selected.
    "DAY_OF_WEEK" -> 0x7F
    else -> 0
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditAlarmScreen(
    alarmId: Long?,
    onBack: () -> Unit,
    viewModel: AlarmViewModel = viewModel()
) {
    val context = LocalContext.current
    val now = Calendar.getInstance()

    // rememberSaveable throughout: a rotation used to drop the whole form back to its defaults.
    var hour by rememberSaveable { mutableIntStateOf(now.get(Calendar.HOUR_OF_DAY)) }
    var minute by rememberSaveable { mutableIntStateOf(now.get(Calendar.MINUTE)) }
    var label by rememberSaveable { mutableStateOf("") }
    var enabled by rememberSaveable { mutableStateOf(true) }
    var repeatDays by rememberSaveable { mutableIntStateOf(0) }
    var repeatOffset by rememberSaveable { mutableIntStateOf(1) }
    var isCustomMode by rememberSaveable { mutableStateOf(false) }
    var repeatCfgJson by rememberSaveable { mutableStateOf("") }
    var ringtoneUri by rememberSaveable { mutableStateOf("") }
    var snoozeMinutes by rememberSaveable { mutableIntStateOf(5) }
    var vibrate by rememberSaveable { mutableStateOf(true) }
    var fadeIn by rememberSaveable { mutableStateOf(true) }
    var deleteAfterRing by rememberSaveable { mutableStateOf(false) }
    var loaded by rememberSaveable { mutableStateOf(alarmId == null) }
    var previewText by remember { mutableStateOf("") }

    // Dialog state
    var showRepeatDialog by rememberSaveable { mutableStateOf(false) }
    var showSnoozeDialog by rememberSaveable { mutableStateOf(false) }

    if (alarmId != null && !loaded) {
        LaunchedEffect(alarmId) {
            viewModel.getById(alarmId) { alarm ->
                alarm?.let {
                    hour = it.hour; minute = it.minute; label = it.label
                    enabled = it.enabled
                    repeatDays = it.repeatDays; repeatOffset = it.repeatOffset
                    ringtoneUri = it.ringtoneUri; snoozeMinutes = it.snoozeMinutes
                    vibrate = it.vibrate
                    fadeIn = it.fadeIn
                    deleteAfterRing = it.deleteAfterRing
                    repeatCfgJson = it.repeatConfig
                    // Detect custom mode: has day bits but no special flag
                    val hasDayBits = (it.repeatDays and 0x7F) != 0
                    val noSpecial = (it.repeatDays and 0xF80) == 0
                    isCustomMode = hasDayBits && noSpecial && it.repeatDays != 0x7F
                }
                loaded = true
            }
        }
    }

    LaunchedEffect(hour, minute, repeatDays, repeatCfgJson) {
        if (loaded) {
            previewText = withContext(Dispatchers.IO) {
                val a = Alarm(id = 0, hour = hour, minute = minute,
                    repeatDays = repeatDays, repeatOffset = repeatOffset,
                    enabled = true, repeatConfig = repeatCfgJson)
                com.tanb.alarmclock.alarm.AlarmScheduler(context).getNextTriggerTimeText(a)
            }
        }
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                ?.let { uri ->
                    ringtoneUri = uri.toString()
                    // Preview selected ringtone
                    com.tanb.alarmclock.alarm.AlarmSoundManager.preview(context, ringtoneUri)
                }
        }
    }

    val ringtoneName = remember(ringtoneUri) {
        if (ringtoneUri.isNotEmpty()) {
            try { RingtoneManager.getRingtone(context, Uri.parse(ringtoneUri))?.getTitle(context) ?: "自定义" }
            catch (_: Exception) { "自定义" }
        } else "默认"
    }

    // Derived. The stored value is kept in the list so a snooze configured outside the presets
    // shows as itself instead of being silently rewritten to the first entry.
    val snoozeOptions = (listOf(1, 5, 10, 15, 30) + snoozeMinutes).distinct().sorted()
    val snoozeLabels = snoozeOptions.map { "${it}分钟" }
    val snoozeIndex = snoozeOptions.indexOf(snoozeMinutes).coerceAtLeast(0)

    // Build repeat display text
    val repeatDisplayText = formatRepeatLabel(
        repeatDays = repeatDays,
        repeatOffset = repeatOffset,
        repeatConfig = repeatCfgJson,
        customMode = isCustomMode,
        emptyText = "仅一次"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (alarmId == null) "添加闹钟" else "编辑闹钟") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (alarmId != null) {
                        IconButton(onClick = {
                            viewModel.delete(Alarm(id = alarmId, hour = 0, minute = 0))
                            onBack()
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    IconButton(onClick = {
                        viewModel.save(Alarm(
                            id = alarmId ?: 0L, hour = hour, minute = minute,
                            enabled = enabled,
                            label = label, repeatDays = repeatDays, repeatOffset = repeatOffset,
                            ringtoneUri = ringtoneUri, snoozeMinutes = snoozeMinutes, vibrate = vibrate, fadeIn = fadeIn,
                            repeatConfig = repeatCfgJson, deleteAfterRing = deleteAfterRing
                        ))
                        onBack()
                    }) { Icon(Icons.Default.Check, contentDescription = "保存") }
                }
            )
        }
    ) { padding ->
        if (!loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // ═══ Time picker ═══
                Spacer(Modifier.height(8.dp))
                TimePickerSection(hour, minute, { hour = it }, { minute = it })

                if (previewText.isNotEmpty()) {
                    Text("下次响铃：$previewText",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                HorizontalDivider(Modifier.padding(horizontal = 24.dp))

                // ═══ Label ═══
                val labelSuggestions = listOf("起床", "睡觉", "吃药", "开会", "上课", "运动", "喝水", "休息", "上班", "下班")
                var labelExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = labelExpanded,
                    onExpandedChange = { labelExpanded = it }
                ) {
                    OutlinedTextField(
                        value = label, onValueChange = { label = it },
                        label = { Text("标签") },
                        placeholder = { Text("起床、开会…") },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).menuAnchor(),
                        singleLine = true, textStyle = MaterialTheme.typography.bodyLarge,
                        trailingIcon = {
                            TextButton(onClick = { labelExpanded = true }) {
                                Text("常用", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    )
                    ExposedDropdownMenu(
                        expanded = labelExpanded,
                        onDismissRequest = { labelExpanded = false }
                    ) {
                        labelSuggestions.forEach { s ->
                            DropdownMenuItem(text = { Text(s) }, onClick = { label = s; labelExpanded = false })
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(horizontal = 24.dp))

                // ═══ Repeat type — clickable row ═══
                ClickableSettingRow(
                    label = "重复类型",
                    value = repeatDisplayText,
                    onClick = { showRepeatDialog = true }
                )

                HorizontalDivider(Modifier.padding(horizontal = 24.dp))

                // ═══ Sound & Vibration ═══
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            val uri = if (ringtoneUri.isNotEmpty()) Uri.parse(ringtoneUri) else null
                            ringtoneLauncher.launch(
                                android.content.Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "选择闹钟铃声")
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, uri)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                }
                            )
                        }
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.MusicNote, null, Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text("铃声", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        com.tanb.alarmclock.alarm.AlarmSoundManager.preview(context, ringtoneUri)
                    }) { Text("试听", style = MaterialTheme.typography.labelMedium) }
                    Text(ringtoneName, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(0.5f))
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("振动", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = vibrate, onCheckedChange = { vibrate = it })
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("铃声渐响", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = fadeIn, onCheckedChange = { fadeIn = it })
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("响铃后删除", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = deleteAfterRing, onCheckedChange = { deleteAfterRing = it })
                }

                HorizontalDivider(Modifier.padding(horizontal = 24.dp))

                // ═══ Snooze — clickable row ═══
                ClickableSettingRow(
                    label = "贪睡时长",
                    value = snoozeLabels[snoozeIndex],
                    onClick = { showSnoozeDialog = true }
                )

                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // ── Dialogs ──

    if (showRepeatDialog) {
        // Parse current config for editing; an alarm that only has the legacy bitmask opens with
        // that rule translated into conditions rather than blank.
        val currentCfg = remember(repeatCfgJson) {
            val parsed = RepeatConfigSerializer.parseConfig(repeatCfgJson)
            if (parsed.conditions.isNotEmpty()) parsed
            else RepeatConfig(legacyRepeatToConditions(repeatDays, repeatOffset), "AND")
        }
        var dlgConditions by remember { mutableStateOf(currentCfg.conditions.toMutableList()) }
        var dlgAndOr by remember { mutableStateOf(currentCfg.andOr) }

        AlertDialog(
            onDismissRequest = { showRepeatDialog = false },
            title = { Text("重复条件") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    // Condition list
                    dlgConditions.forEachIndexed { idx, cond ->
                        ConditionCard(
                            condition = cond,
                            onTypeChange = { newType ->
                                val updated = dlgConditions.toMutableList()
                                updated[idx] = cond.copy(type = newType, param = defaultParamFor(newType))
                                dlgConditions = updated
                            },
                            onModeChange = { newMode ->
                                val updated = dlgConditions.toMutableList()
                                updated[idx] = cond.copy(mode = newMode)
                                dlgConditions = updated
                            },
                            onParamChange = { newParam ->
                                val updated = dlgConditions.toMutableList()
                                updated[idx] = cond.copy(param = newParam)
                                dlgConditions = updated
                            },
                            onDelete = {
                                dlgConditions = dlgConditions.toMutableList().also { it.removeAt(idx) }
                            }
                        )
                        if (idx < dlgConditions.size - 1) {
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider()
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Add condition button
                    OutlinedButton(
                        onClick = {
                            dlgConditions = dlgConditions.toMutableList().also {
                                it.add(RepeatCondition("WORKDAY", "YES"))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("+ 添加条件") }

                    if (dlgConditions.size >= 2) {
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("条件关系：", style = MaterialTheme.typography.bodyMedium)
                            FilterChip(selected = dlgAndOr == "AND", onClick = { dlgAndOr = "AND" },
                                label = { Text("且") })
                            Spacer(Modifier.width(8.dp))
                            FilterChip(selected = dlgAndOr == "OR", onClick = { dlgAndOr = "OR" },
                                label = { Text("或") })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val active = dlgConditions.filter { it.type.isNotEmpty() }
                    // No conditions means one-time: store no JSON at all. An empty conditions array
                    // still serializes to a non-blank string, which the scheduler would read as a
                    // repeat rule and re-arm the alarm every day.
                    repeatCfgJson = if (active.isEmpty()) ""
                    else RepeatConfigSerializer.toJson(RepeatConfig(active, dlgAndOr))
                    // Keep the legacy field in sync for backward compatibility
                    repeatDays = if (active.isEmpty()) 0 else 0x8000
                    showRepeatDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showRepeatDialog = false }) { Text("取消") }
            }
        )
    }

    if (showSnoozeDialog) {
        PickerDialog(
            title = "贪睡时长",
            items = snoozeLabels,
            selectedIndex = snoozeIndex,
            onSelected = { snoozeMinutes = snoozeOptions[it] },
            onDismiss = { showSnoozeDialog = false }
        )
    }
}

// ── ClickableSettingRow ─────────────────────────────────────

@Composable
private fun ClickableSettingRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(0.5f))
    }
}

// ── PickerDialog ─────────────────────────────────────────────

@Composable
private fun PickerDialog(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            WheelPicker(
                items = items,
                selectedIndex = selectedIndex,
                onSelected = onSelected,
                itemHeight = 44.dp,
                visibleCount = 3
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("确定") }
        }
    )
}

// ── WheelPicker ──────────────────────────────────────────────

@Composable
private fun WheelPicker(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    itemHeight: Dp = 40.dp,
    visibleCount: Int = 3,
    circular: Boolean = false,
    textStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium
) {
    val n = items.size
    val density = LocalDensity.current
    val itemH = with(density) { itemHeight.roundToPx() }
    val coroutineScope = rememberCoroutineScope()

    if (!circular) {
        // ── Non-circular: original implementation ──
        val scrollState = rememberScrollState(initial = selectedIndex * itemH)
        val centerIdx by remember {
            derivedStateOf {
                ((scrollState.value + itemH / 2) / itemH).coerceIn(0, n - 1)
            }
        }
        LaunchedEffect(selectedIndex) {
            if (selectedIndex * itemH != scrollState.value) {
                scrollState.animateScrollTo(selectedIndex * itemH)
            }
        }
        LaunchedEffect(scrollState.isScrollInProgress) {
            if (!scrollState.isScrollInProgress) {
                onSelected(centerIdx)
            }
        }

        Box(
            modifier = modifier.fillMaxWidth().height(itemHeight * visibleCount)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(Modifier.fillMaxWidth().height(itemHeight).align(Alignment.Center)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)))
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(scrollState)
                    .padding(vertical = itemHeight * (visibleCount / 2)),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                items.forEachIndexed { index, label ->
                    val dist = abs(index - centerIdx)
                    Box(Modifier.fillMaxWidth().height(itemHeight)
                            .clickable { coroutineScope.launch { scrollState.animateScrollTo(index * itemH) } },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = label, style = textStyle,
                            fontWeight = if (dist == 0) FontWeight.Bold else FontWeight.Normal,
                            color = when (dist) {
                                0 -> MaterialTheme.colorScheme.primary
                                1 -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
                            }, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    } else {
        // ── Circular: LazyColumn with infinite-feel via on-the-fly edge wrapping ──
        val repeatCount = maxOf(101, 20000 / n + 1)  // ~20000 virtual items
        val padCount = visibleCount / 2  // one spacer at each end for visual padding
        val totalItems = n * repeatCount + padCount * 2
        val midIdx = totalItems / 2
        val startIdx = midIdx - (midIdx % n) + selectedIndex + padCount

        val listState = rememberLazyListState()
        var ignoreSnap by remember { mutableStateOf(false) }
        var edgeJumping by remember { mutableStateOf(false) }

        // Initialize scroll position so selectedIndex is at center
        LaunchedEffect(Unit) {
            listState.scrollToItem(startIdx - visibleCount / 2)
        }

        // Center index: use scrollOffset for pixel-precise center calculation
        val vhPx = itemH * visibleCount  // viewport height in pixels
        val centerIdx by remember {
            derivedStateOf {
                val fi = listState.firstVisibleItemIndex
                val fo = listState.firstVisibleItemScrollOffset
                // center item index in virtual list = fi + (fo + vhPx/2) / itemH
                val center = fi + (fo + vhPx / 2) / itemH
                val mod = center % n
                if (mod < 0) mod + n else mod
            }
        }

        // Sync external selection changes
        LaunchedEffect(selectedIndex) {
            val fi = listState.firstVisibleItemIndex
            if (fi < padCount) return@LaunchedEffect
            val fo = listState.firstVisibleItemScrollOffset
            val currentCenter = fi + (fo + vhPx / 2) / itemH
            val currentMod = ((currentCenter % n) + n) % n
            if (selectedIndex != currentMod) {
                val target = currentCenter - currentMod + selectedIndex
                ignoreSnap = true
                listState.animateScrollToItem(target - visibleCount / 2)
            }
        }

        // ═══ Continuously wrap when near edges (the key to infinite feel) ═══
        LaunchedEffect(Unit) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .collect { fi ->
                    if (edgeJumping) return@collect
                    val jumpBy = n * (repeatCount / 5)  // jump 20% of total at once
                    val contentStart = padCount + n * 3
                    val contentEnd = totalItems - padCount - n * 3 - visibleCount
                    if (fi < contentStart) {
                        edgeJumping = true
                        listState.scrollToItem(fi + jumpBy, 0)
                        edgeJumping = false
                    } else if (fi > contentEnd) {
                        edgeJumping = true
                        listState.scrollToItem(fi - jumpBy, 0)
                        edgeJumping = false
                    }
                }
        }

        // When scroll stops, snap to center + notify parent
        LaunchedEffect(listState.isScrollInProgress) {
            if (!listState.isScrollInProgress) {
                onSelected(centerIdx)
                // Snap: animate the nearest item with value centerIdx to exact center
                if (!ignoreSnap) {
                    val fi = listState.firstVisibleItemIndex
                    val fo = listState.firstVisibleItemScrollOffset
                    val currentCenter = fi + (fo + vhPx / 2).toFloat() / itemH
                    // Find nearest index in LazyColumn where index % n == centerIdx
                    val base = ((currentCenter / n).toInt() * n + centerIdx).toLong()
                    val candidates = listOf(base - n, base, base + n)
                    val bestIdx = candidates.minByOrNull { kotlin.math.abs(it - currentCenter) } ?: base
                    listState.animateScrollToItem((bestIdx - visibleCount / 2).toInt())
                }
                ignoreSnap = false
            }
        }

        Box(
            modifier = modifier.fillMaxWidth().height(itemHeight * visibleCount)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(Modifier.fillMaxWidth().height(itemHeight).align(Alignment.Center)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)))

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                items(totalItems) { index ->
                    // Spacer items for visual padding at top and bottom
                    val isSpacer = index < padCount || index >= totalItems - padCount
                    if (isSpacer) {
                        Box(Modifier.fillMaxWidth().height(itemHeight))
                        return@items
                    }
                    val itemIdx = index % n
                    val rawDist = abs(itemIdx - centerIdx)
                    val dist = minOf(rawDist, n - rawDist)
                    Box(
                        modifier = Modifier.fillMaxWidth().height(itemHeight)
                            .clickable {
                                ignoreSnap = true
                                val fi = listState.firstVisibleItemIndex
                                val fo = listState.firstVisibleItemScrollOffset
                                val currentCenter = fi + (fo + vhPx / 2) / itemH
                                val currentMod = ((currentCenter % n) + n) % n
                                val target = currentCenter - currentMod + itemIdx
                                coroutineScope.launch { listState.animateScrollToItem(target - visibleCount / 2) }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = items[itemIdx], style = textStyle,
                            fontWeight = if (dist == 0) FontWeight.Bold else FontWeight.Normal,
                            color = when (dist) {
                                0 -> MaterialTheme.colorScheme.primary
                                1 -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
                            }, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

// ── Helpers ──────────────────────────────────────────────────

@Composable
private fun TimePickerSection(
    hour: Int, minute: Int,
    onHourChange: (Int) -> Unit, onMinuteChange: (Int) -> Unit
) {
    val hourItems = (0..23).map { "%02d".format(it) }
    val minuteItems = (0..59).map { "%02d".format(it) }
    val timeTextStyle = MaterialTheme.typography.headlineMedium.copy(fontSize = 36.sp, lineHeight = 40.sp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        WheelPicker(
            items = hourItems,
            selectedIndex = hour,
            onSelected = { onHourChange(it) },
            itemHeight = 48.dp,
            visibleCount = 5,
            circular = true,
            textStyle = timeTextStyle,
            modifier = Modifier.weight(1f)
        )
        Text(":", style = timeTextStyle, modifier = Modifier.padding(horizontal = 8.dp))
        WheelPicker(
            items = minuteItems,
            selectedIndex = minute,
            onSelected = { onMinuteChange(it) },
            itemHeight = 48.dp,
            visibleCount = 5,
            circular = true,
            textStyle = timeTextStyle,
            modifier = Modifier.weight(1f)
        )
    }
}

// ── ConditionCard ─────────────────────────────────────────────

@Composable
private fun ConditionCard(
    condition: RepeatCondition,
    onTypeChange: (String) -> Unit,
    onModeChange: (String) -> Unit,
    onParamChange: (Int) -> Unit,
    onDelete: () -> Unit
) {
    val condTypeLabels = mapOf(
        "WORKDAY" to "工作日", "HOLIDAY" to "节假日",
        "LAST_REST" to "节假日最后一天",
        "BEFORE_REST" to "节前N天", "NTH_WORKDAY" to "第N工作日",
        "DAY_OF_WEEK" to "星期几", "SHIFT" to "轮班"
    )
    val condModeLabels = mapOf("YES" to "响铃", "NO" to "不响")

    var showTypeMenu by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Type dropdown
            Box {
                TextButton(onClick = { showTypeMenu = true }) {
                    Text(condTypeLabels[condition.type] ?: condition.type, style = MaterialTheme.typography.bodyLarge)
                }
                DropdownMenu(expanded = showTypeMenu, onDismissRequest = { showTypeMenu = false }) {
                    condTypeLabels.forEach { (key, label) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { onTypeChange(key); showTypeMenu = false })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            // Mode dropdown
            Box {
                TextButton(onClick = { showModeMenu = true }) {
                    Text(condModeLabels[condition.mode] ?: condition.mode, style = MaterialTheme.typography.bodyMedium,
                        color = if (condition.mode == "NO") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                DropdownMenu(expanded = showModeMenu, onDismissRequest = { showModeMenu = false }) {
                    condModeLabels.forEach { (key, label) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { onModeChange(key); showModeMenu = false })
                    }
                }
            }
            // Delete button
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Delete, "删除", Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Parameter chips (if needed)
        if (condition.type == "BEFORE_REST" || condition.type == "NTH_WORKDAY") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 2, 3).forEach { n ->
                    FilterChip(selected = condition.param == n, onClick = { onParamChange(n) },
                        label = { Text("${n}天", style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.height(28.dp))
                }
            }
        }

        if (condition.type == "DAY_OF_WEEK") {
            val days = listOf("日", "一", "二", "三", "四", "五", "六")
            // The engine reads an empty mask as "every day", so show it that way - otherwise the
            // card looked empty while the alarm matched every day.
            val mask = if (condition.param == 0) 0x7F else condition.param
            for (row in listOf(0..3, 4..6)) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    row.forEach { i ->
                        val sel = (mask shr i and 1) == 1
                        FilterChip(selected = sel, onClick = { onParamChange(mask xor (1 shl i)) },
                            label = { Text(days[i], fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.height(28.dp))
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }

        if (condition.type == "SHIFT") {
            val shiftPresets = listOf(
                "上1休1" to 1, "上2休2" to 2, "上3休1" to 1,
                "上4休2" to 2, "上5休2" to 2, "上6休1" to 1,
            )
            shiftPresets.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { (label, restDays) ->
                        val wd = label.substringAfter("上").substringBefore("休").toIntOrNull() ?: 0
                        val po = HolidayRepository.packShift(wd, restDays)
                        FilterChip(selected = condition.param == po, onClick = { onParamChange(po) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) })
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}
