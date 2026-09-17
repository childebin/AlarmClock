package com.tanb.alarmclock.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.OffsetDateTime
import java.util.Date
import java.util.Locale

/** Thrown when the file the user picked is not a backup this app can restore. */
class BackupFormatException(message: String) : Exception(message)

/**
 * Reads and writes the alarm backup file.
 *
 * The document is plain JSON so a backup stays inspectable - and hand-editable - in any text
 * editor. It carries a format marker and a version so a foreign file is rejected outright, and it
 * deliberately does **not** carry the alarms' `id`s: an imported alarm is always a brand-new row,
 * which is what makes "append" work at all.
 */
object AlarmBackup {
    const val FORMAT = "alarmclock-backup"
    const val VERSION = 1

    private const val KEY_FORMAT = "format"
    private const val KEY_VERSION = "version"
    private const val KEY_EXPORTED_AT = "exportedAt"
    private const val KEY_ALARM_COUNT = "alarmCount"
    private const val KEY_ALARMS = "alarms"

    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LABEL = "label"
    private const val KEY_REPEAT_DAYS = "repeatDays"
    private const val KEY_RINGTONE_URI = "ringtoneUri"
    private const val KEY_SNOOZE_MINUTES = "snoozeMinutes"
    private const val KEY_VIBRATE = "vibrate"
    private const val KEY_FADE_IN = "fadeIn"
    private const val KEY_REPEAT_OFFSET = "repeatOffset"
    private const val KEY_REPEAT_CONFIG = "repeatConfig"
    private const val KEY_DELETE_AFTER_RING = "deleteAfterRing"

    /**
     * Bounds for the fields that are clamped rather than rejected.
     *
     * Only the fields that decide *when* an alarm rings are worth rejecting a file over. A cosmetic
     * value that is out of range is not a reason to refuse an otherwise-restorable backup, so it is
     * pulled back into range instead.
     */
    private const val MAX_LABEL_LENGTH = 200
    private const val MIN_SNOOZE_MINUTES = 1
    private const val MAX_SNOOZE_MINUTES = 1440
    private const val MAX_REPEAT_DAYS = 0xFFF

    fun suggestedFileName(): String =
        "alarmclock-backup-" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".json"

    fun encode(alarms: List<Alarm>): String {
        val array = JSONArray()
        for (alarm in alarms) {
            array.put(encodeAlarm(alarm))
        }
        val root = JSONObject()
        root.put(KEY_FORMAT, FORMAT)
        root.put(KEY_VERSION, VERSION)
        root.put(KEY_EXPORTED_AT, OffsetDateTime.now().toString())
        root.put(KEY_ALARM_COUNT, alarms.size)
        root.put(KEY_ALARMS, array)
        // Indented rather than compact: a backup the user may open by hand should be readable.
        return root.toString(2)
    }

    /**
     * @throws BackupFormatException when [text] is not a backup this app wrote.
     *
     * The whole file is rejected rather than skipping individual entries, so the count shown in the
     * import dialog is always the count that actually lands in the database.
     */
    fun decode(text: String): List<Alarm> {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupFormatException("不是有效的 JSON 文件")
        }
        if (root.optString(KEY_FORMAT, "") != FORMAT) {
            throw BackupFormatException("这不是闹钟备份文件")
        }
        val version = root.optInt(KEY_VERSION, -1)
        if (version < 1 || version > VERSION) {
            throw BackupFormatException("备份文件版本不支持（v$version）")
        }
        val array = root.optJSONArray(KEY_ALARMS)
            ?: throw BackupFormatException("备份文件缺少闹钟列表")
        // Only checked when present, so a hand-written file without the count still imports.
        if (root.has(KEY_ALARM_COUNT) && root.optInt(KEY_ALARM_COUNT, -1) != array.length()) {
            throw BackupFormatException("备份文件已损坏（条数与内容对不上）")
        }

        val alarms = ArrayList<Alarm>(array.length())
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i)
                ?: throw BackupFormatException("第 ${i + 1} 条闹钟格式不正确")
            alarms.add(decodeAlarm(entry, i))
        }
        return alarms
    }

    private fun encodeAlarm(alarm: Alarm): JSONObject {
        val obj = JSONObject()
        obj.put(KEY_HOUR, alarm.hour)
        obj.put(KEY_MINUTE, alarm.minute)
        obj.put(KEY_ENABLED, alarm.enabled)
        obj.put(KEY_LABEL, alarm.label)
        obj.put(KEY_REPEAT_DAYS, alarm.repeatDays)
        obj.put(KEY_RINGTONE_URI, alarm.ringtoneUri)
        obj.put(KEY_SNOOZE_MINUTES, alarm.snoozeMinutes)
        obj.put(KEY_VIBRATE, alarm.vibrate)
        obj.put(KEY_FADE_IN, alarm.fadeIn)
        obj.put(KEY_REPEAT_OFFSET, alarm.repeatOffset)
        // Nested rather than an escaped string, so the file stays diffable. Parsing first also
        // drops junk that the old single-flag format may have left in this column.
        val config = RepeatConfigSerializer.fromJson(alarm.repeatConfig)
        if (config != null) {
            obj.put(KEY_REPEAT_CONFIG, JSONObject(RepeatConfigSerializer.toJson(config)))
        }
        obj.put(KEY_DELETE_AFTER_RING, alarm.deleteAfterRing)
        return obj
    }

    private fun decodeAlarm(obj: JSONObject, index: Int): Alarm {
        val hour = obj.optInt(KEY_HOUR, -1)
        val minute = obj.optInt(KEY_MINUTE, -1)
        if (hour !in 0..23 || minute !in 0..59) {
            throw BackupFormatException("第 ${index + 1} 条闹钟的时间不合法")
        }
        return Alarm(
            // Fresh row: ids belong to the database being imported into, not to the file.
            id = 0,
            hour = hour,
            minute = minute,
            enabled = obj.optBoolean(KEY_ENABLED, true),
            label = obj.optString(KEY_LABEL, "").take(MAX_LABEL_LENGTH),
            repeatDays = obj.optInt(KEY_REPEAT_DAYS, 0).coerceIn(0, MAX_REPEAT_DAYS),
            ringtoneUri = obj.optString(KEY_RINGTONE_URI, ""),
            snoozeMinutes = obj.optInt(KEY_SNOOZE_MINUTES, 5)
                .coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES),
            vibrate = obj.optBoolean(KEY_VIBRATE, true),
            fadeIn = obj.optBoolean(KEY_FADE_IN, true),
            repeatOffset = obj.optInt(KEY_REPEAT_OFFSET, 0).coerceAtLeast(0),
            repeatConfig = decodeRepeatConfig(obj, index),
            deleteAfterRing = obj.optBoolean(KEY_DELETE_AFTER_RING, false)
        )
    }

    /**
     * Condition types and modes this version does not know are kept verbatim. The serializer is
     * string-based and `AlarmScheduler.evaluateCondition` treats an unknown type as "no
     * constraint", so a backup written by a newer build still imports instead of being rejected.
     */
    private fun decodeRepeatConfig(obj: JSONObject, index: Int): String {
        val raw: Any? = obj.opt(KEY_REPEAT_CONFIG)
        if (raw == null || raw == JSONObject.NULL) return ""
        if (raw !is JSONObject) {
            throw BackupFormatException("第 ${index + 1} 条闹钟的重复规则格式不正确")
        }
        val config = RepeatConfigSerializer.fromJson(raw.toString())
            ?: throw BackupFormatException("第 ${index + 1} 条闹钟的重复规则无法解析")
        return RepeatConfigSerializer.toJson(config)
    }
}
