package com.tanb.alarmclock.ui.screen

import com.tanb.alarmclock.data.Alarm
import com.tanb.alarmclock.data.HolidayRepository
import com.tanb.alarmclock.data.RepeatConfigSerializer

/**
 * Render an alarm's repeat rule into a short human-readable label.
 * Shared by HomeScreen and AddEditAlarmScreen so the two stay consistent.
 */
/**
 * Whether the alarm actually repeats. An empty condition list serializes to a non-blank string, so
 * a plain `isNotBlank()` check would report a one-time alarm as repeating (and the scheduler used
 * to re-arm it daily). Keep this in sync with AlarmScheduler.hasRepeat.
 */
fun hasRepeatRule(alarm: Alarm): Boolean =
    alarm.repeatDays != 0 ||
            (alarm.repeatConfig.isNotBlank() &&
                    RepeatConfigSerializer.isActive(RepeatConfigSerializer.parseConfig(alarm.repeatConfig)))

fun formatRepeatLabel(
    repeatDays: Int,
    repeatOffset: Int = 0,
    repeatConfig: String = "",
    customMode: Boolean = false,
    emptyText: String = ""
): String {
    // New multi-condition format
    if (repeatConfig.isNotBlank() &&
        RepeatConfigSerializer.isActive(RepeatConfigSerializer.parseConfig(repeatConfig))
    ) {
        val cfg = RepeatConfigSerializer.parseConfig(repeatConfig)
        val parts = cfg.conditions.map { cond ->
            val label = conditionLabel(cond.type, cond.param)
            if (cond.mode == "NO") "不$label" else label
        }
        return parts.joinToString(if (cfg.andOr == "AND") " 且 " else " 或 ")
    }

    // Legacy custom day-bit mode (only meaningful in the editor)
    if (customMode) {
        val sel = selectedDayNames(repeatDays)
        return if (sel.isEmpty()) "自定义" else "自定义(${sel.joinToString(" ")})"
    }

    if (repeatDays == 0) return emptyText

    return when {
        (repeatDays and HolidayRepository.REPEAT_WORKDAY) != 0 -> "法定工作日"
        (repeatDays and HolidayRepository.REPEAT_WORKDAY_NOT_BEFORE) != 0 -> "工作日(不含节前)"
        (repeatDays and HolidayRepository.REPEAT_NON_WORKDAY) != 0 -> "法定节假日"
        (repeatDays and HolidayRepository.REPEAT_BEFORE_REST) != 0 -> "法定节假日前${repeatOffset}天"
        (repeatDays and HolidayRepository.REPEAT_NTH_WORKDAY) != 0 -> "法定工作日第${repeatOffset}天"
        (repeatDays and HolidayRepository.REPEAT_SHIFT) != 0 -> {
            val offset = if (repeatOffset >= 16) repeatOffset else HolidayRepository.packShift(5, 2)
            "轮班(上${HolidayRepository.shiftWorkDays(offset)}休${HolidayRepository.shiftRestDays(offset)})"
        }
        repeatDays == 0x7F -> "每天"
        repeatDays == 62 -> "周一至周五"
        repeatDays == 65 -> "周末"
        else -> {
            val sel = selectedDayNames(repeatDays)
            if (sel.isEmpty()) "未设置" else sel.joinToString(" ")
        }
    }
}

fun formatRepeatLabel(alarm: Alarm): String =
    formatRepeatLabel(alarm.repeatDays, alarm.repeatOffset, alarm.repeatConfig)

private fun conditionLabel(type: String, param: Int): String = when (type) {
    "WORKDAY" -> "工作日"
    "HOLIDAY" -> "节假日"
    "LAST_REST" -> "节假日最后一天"
    "BEFORE_REST" -> "节前${param.coerceAtLeast(1)}天"
    "NTH_WORKDAY" -> "第${param.coerceAtLeast(1)}工作日"
    "DAY_OF_WEEK" -> {
        val names = listOf("日", "一", "二", "三", "四", "五", "六")
        val sel = (0..6).filter { (param shr it and 1) == 1 }.map { names[it] }
        if (sel.isEmpty()) "每周" else sel.joinToString("/")
    }
    "SHIFT" -> "轮班(上${HolidayRepository.shiftWorkDays(param)}休${HolidayRepository.shiftRestDays(param)})"
    else -> type
}

private fun selectedDayNames(mask: Int): List<String> {
    val names = listOf("日", "一", "二", "三", "四", "五", "六")
    return (0..6).filter { (mask shr it and 1) == 1 }.map { names[it] }
}
