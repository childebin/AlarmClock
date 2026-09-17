package com.tanb.alarmclock.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.tanb.alarmclock.data.Alarm
import com.tanb.alarmclock.data.AlarmDatabase
import com.tanb.alarmclock.data.HolidayRepository
import com.tanb.alarmclock.data.RepeatConfigSerializer
import com.tanb.alarmclock.data.RepeatCondition
import com.tanb.alarmclock.MainActivity
import java.text.SimpleDateFormat
import java.util.*

class AlarmScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val holidayRepo = HolidayRepository(context)

    suspend fun schedule(alarm: Alarm) {
        if (!alarm.enabled) return
        val triggerTime = calculateNextTriggerTime(alarm)
        val pendingIntent = createPendingIntent(alarm)
        setAlarmClock(triggerTime, pendingIntent)
        // Also schedule pre-alarm notification
        schedulePreAlarm(alarm)
    }

    /**
     * Arm [alarm] for its occurrence *after* the one a reminder just announced, leaving the repeat
     * rule untouched. This is what 「跳过本次」 on the pre-alarm reminder means.
     *
     * A plain [schedule] cannot do this: it asks for the next trigger from *now*, and while the
     * reminder is on screen the announced occurrence is still in the future, so it computes that
     * very occurrence and the alarm rings anyway. The occurrence to step over is therefore taken
     * as the seed for the search.
     */
    suspend fun scheduleAfterSkipping(alarm: Alarm) {
        // The reminder is posted 30 minutes ahead and is dropped the moment the alarm fires, so
        // while it is on screen the occurrence it announced is still the next one from now.
        val skipped = calculateNextTriggerTime(alarm)
        cancel(alarm)
        if (!alarm.enabled) return
        setAlarmClock(calculateNextTriggerTime(alarm, skipped), createPendingIntent(alarm))
        schedulePreAlarm(alarm, skipped)
    }

    /**
     * Schedule the ringing alarm via [AlarmManager.setAlarmClock]: the system never defers these,
     * they are exempt from the Doze rate limit, and they register as the device's next alarm.
     */
    private fun setAlarmClock(triggerTime: Long, pendingIntent: PendingIntent) {
        val showIntent = PendingIntent.getActivity(
            context,
            SHOW_INTENT_REQUEST_CODE,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerTime, showIntent),
                pendingIntent
            )
        } catch (e: SecurityException) {
            // Exact-alarm permission was revoked; fall back to an inexact alarm so it still fires.
            android.util.Log.w("AlarmScheduler", "setAlarmClock denied, falling back to inexact", e)
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
        }
    }

    fun scheduleSnooze(alarm: Alarm, snoozeCount: Int = 0) {
        val snoozeTime = System.currentTimeMillis() + alarm.snoozeMinutes * 60 * 1000L
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_ALARM_LABEL, alarm.label)
            putExtra(EXTRA_SNOOZE, true)
            putExtra(EXTRA_SNOOZE_COUNT, snoozeCount)
            putExtra(EXTRA_FADE_IN, alarm.fadeIn)
            putExtra(EXTRA_RINGTONE_URI, alarm.ringtoneUri)
            putExtra(EXTRA_VIBRATE, alarm.vibrate)
        }
        // Own request code: the regular reschedule of the alarm that just fired runs concurrently,
        // and sharing a PendingIntent would let either one silently replace the other.
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt() + SNOOZE_OFFSET,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        setAlarmClock(snoozeTime, pendingIntent)
        // Leave a hint in the shade: once the ringing notification is gone, nothing else
        // tells the user an alarm is still pending.
        AlarmNotifications.showSnoozeHint(context, alarm)
    }

    /** Drop a pending snooze, leaving the alarm's regular schedule untouched. */
    fun cancelSnooze(alarmId: Long) {
        alarmManager.cancel(broadcastPendingIntent(alarmId.toInt() + SNOOZE_OFFSET))
    }

    /**
     * Schedule a pre-alarm notification 30 minutes before the alarm.
     *
     * [from] seeds the search for the next occurrence and defaults to now.
     * [scheduleAfterSkipping] passes the occurrence it stepped over, so the reminder lands on the
     * one after it rather than announcing the alarm the user just dismissed.
     */
    suspend fun schedulePreAlarm(alarm: Alarm, from: Long = System.currentTimeMillis()) {
        // One-time (and disabled) alarms get no reminder; drop one an earlier edit may have left
        // behind, otherwise a repeating alarm turned into a one-time alarm keeps announcing itself.
        if (!alarm.enabled || !hasRepeat(alarm)) {
            cancelPreAlarm(alarm.id)
            return
        }
        val triggerTime = calculateNextTriggerTime(alarm, from)
        val preTime = triggerTime - 30 * 60 * 1000L
        if (preTime <= System.currentTimeMillis()) {
            cancelPreAlarm(alarm.id)
            return
        }
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_ALARM_LABEL, alarm.label)
            putExtra(EXTRA_PRE_ALARM, true)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt() + PRE_ALARM_OFFSET,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Pre-alarm stays on the generic exact API so it does not take over the system "next alarm" display.
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, preTime, pendingIntent)
    }

    fun cancel(alarm: Alarm) {
        alarmManager.cancel(createPendingIntent(alarm))
        // Also cancel pre-alarm and any snooze still waiting to fire
        alarmManager.cancel(broadcastPendingIntent(alarm.id.toInt() + PRE_ALARM_OFFSET))
        alarmManager.cancel(broadcastPendingIntent(alarm.id.toInt() + SNOOZE_OFFSET))
        AlarmNotifications.cancelSnoozeHint(context, alarm.id)
        AlarmNotifications.cancelPreAlarmHint(context, alarm.id)
    }

    private fun cancelPreAlarm(alarmId: Long) {
        alarmManager.cancel(broadcastPendingIntent(alarmId.toInt() + PRE_ALARM_OFFSET))
        AlarmNotifications.cancelPreAlarmHint(context, alarmId)
    }

    /** Bare matching intent for cancellation: PendingIntent equality ignores extras. */
    private fun broadcastPendingIntent(requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Public method to get formatted next trigger time for display */
    suspend fun getNextTriggerTimeText(alarm: Alarm): String {
        if (!alarm.enabled) return "已关闭"
        val triggerTime = calculateNextTriggerTime(alarm)
        val now = System.currentTimeMillis()
        val diffMs = triggerTime - now
        val diffMin = (diffMs / (1000 * 60)).toInt()
        val diffHours = diffMin / 60
        val cal = Calendar.getInstance().apply { timeInMillis = triggerTime }
        val today = Calendar.getInstance()
        val timeStr = "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))

        val dayNames = listOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1) }
        val dayAfter = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 2) }

        return when {
            diffMs <= 0 -> timeStr
            diffMin < 1 -> "即将响铃"
            diffHours < 1 -> "${diffMin}分钟后"
            isSameDay(cal, today) -> "今天 $timeStr (${diffHours}小时后)"
            isSameDay(cal, tomorrow) -> "明天 $timeStr"
            isSameDay(cal, dayAfter) -> "后天 $timeStr"
            (diffHours / 24) <= 7 -> "${dayNames[cal.get(Calendar.DAY_OF_WEEK) - 1]} $timeStr"
            else -> {
                val fmt = SimpleDateFormat("M月d日", Locale.getDefault())
                "${fmt.format(Date(triggerTime))} $timeStr"
            }
        }
    }

    private fun isSameDay(c1: Calendar, c2: Calendar): Boolean {
        return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
                c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
    }

    private fun createPendingIntent(alarm: Alarm): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_ALARM_LABEL, alarm.label)
            putExtra(EXTRA_FADE_IN, alarm.fadeIn)
            putExtra(EXTRA_RINGTONE_URI, alarm.ringtoneUri)
            putExtra(EXTRA_VIBRATE, alarm.vibrate)
        }
        return PendingIntent.getBroadcast(
            context,
            alarm.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Whether the alarm has a repeat rule at all. An empty condition list serialized as
     * `{"andOr":"AND","conditions":[]}` used to be written for one-time alarms, and keying off
     * `repeatConfig.isNotBlank()` alone made those look like repeating ones.
     */
    private fun hasRepeat(alarm: Alarm): Boolean =
        alarm.repeatDays != 0 ||
                (alarm.repeatConfig.isNotBlank() &&
                        RepeatConfigSerializer.isActive(RepeatConfigSerializer.parseConfig(alarm.repeatConfig)))

    /**
     * The next time this alarm should ring, searching forward from [from] (default: now).
     *
     * [from] is a parameter because "next from now" and "next after the occurrence the user just
     * skipped" are different questions, and only the caller knows which one it is asking.
     */
    private suspend fun calculateNextTriggerTime(
        alarm: Alarm,
        from: Long = System.currentTimeMillis()
    ): Long {
        // Use new multi-condition logic if repeatConfig defines any active condition
        if (alarm.repeatConfig.isNotBlank() &&
            RepeatConfigSerializer.isActive(RepeatConfigSerializer.parseConfig(alarm.repeatConfig))
        ) {
            return calculateNextByConditions(alarm, from)
        }
        // Legacy: single-flag repeat logic
        return calculateNextByBitmask(alarm, from)
    }

    /** New multi-condition repeat logic */
    private suspend fun calculateNextByConditions(alarm: Alarm, from: Long): Long {
        val config = RepeatConfigSerializer.parseConfig(alarm.repeatConfig)
        val conditions = config.conditions.filter { it.mode != "IGNORE" }
        if (conditions.isEmpty()) {
            // No conditions = one-time alarm, return today's time (or tomorrow if passed)
            val now = Calendar.getInstance().apply { timeInMillis = from }
            val triggerCal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, alarm.hour)
                set(Calendar.MINUTE, alarm.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            // A loop rather than a single step: `from` can be a whole day ahead of the calendar the
            // search starts from - an alarm just after midnight, skipped from its reminder the
            // previous evening - and one step would land back on the occurrence being skipped.
            while (triggerCal.timeInMillis <= now.timeInMillis) {
                triggerCal.add(Calendar.DAY_OF_MONTH, 1)
                triggerCal.set(Calendar.HOUR_OF_DAY, alarm.hour)
                triggerCal.set(Calendar.MINUTE, alarm.minute)
                triggerCal.set(Calendar.SECOND, 0)
            }
            return triggerCal.timeInMillis
        }

        val now = Calendar.getInstance().apply { timeInMillis = from }
        val triggerCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, alarm.hour)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (triggerCal.timeInMillis <= now.timeInMillis) {
            triggerCal.add(Calendar.DAY_OF_MONTH, 1)
            triggerCal.set(Calendar.HOUR_OF_DAY, alarm.hour)
            triggerCal.set(Calendar.MINUTE, alarm.minute)
            triggerCal.set(Calendar.SECOND, 0)
        }

        val isAnd = config.andOr == "AND"
        var attempts = 0
        val maxAttempts = 60
        while (attempts < maxAttempts) {
            val allMatch = conditions.all { cond -> evaluateCondition(cond, triggerCal) }
            val anyMatch = conditions.any { cond -> evaluateCondition(cond, triggerCal) }

            val matched = if (isAnd) allMatch else anyMatch
            if (matched) break

            triggerCal.add(Calendar.DAY_OF_MONTH, 1)
            triggerCal.set(Calendar.HOUR_OF_DAY, alarm.hour)
            triggerCal.set(Calendar.MINUTE, alarm.minute)
            triggerCal.set(Calendar.SECOND, 0)
            attempts++
        }
        return triggerCal.timeInMillis
    }

    /** Evaluate a single RepeatCondition against a date */
    private suspend fun evaluateCondition(cond: RepeatCondition, date: Calendar): Boolean {
        val match = when (cond.type) {
            "WORKDAY" -> holidayRepo.isWorkday(date)
            "HOLIDAY" -> !holidayRepo.isWorkday(date)
            "LAST_REST" -> holidayRepo.isLastRestDay(date)
            "BEFORE_REST" -> holidayRepo.isBeforeRestDay(date, cond.param.coerceAtLeast(1))
            "NTH_WORKDAY" -> holidayRepo.isNthWorkday(date, cond.param.coerceAtLeast(1))
            "DAY_OF_WEEK" -> {
                if (cond.param == 0) true
                else {
                    val dow = date.get(Calendar.DAY_OF_WEEK)
                    val bit = when (dow) {
                        Calendar.SUNDAY -> 0
                        Calendar.MONDAY -> 1
                        Calendar.TUESDAY -> 2
                        Calendar.WEDNESDAY -> 3
                        Calendar.THURSDAY -> 4
                        Calendar.FRIDAY -> 5
                        Calendar.SATURDAY -> 6
                        else -> -1
                    }
                    bit >= 0 && ((cond.param shr bit) and 1) == 1
                }
            }
            "SHIFT" -> {
                val wd = HolidayRepository.shiftWorkDays(cond.param)
                val rd = HolidayRepository.shiftRestDays(cond.param)
                holidayRepo.isShiftWorkday(date, wd, rd)
            }
            else -> true
        }
        return if (cond.mode == "NO") !match else match
    }

    /** Legacy single-flag repeat logic (kept intact for backward compat) */
    private suspend fun calculateNextByBitmask(alarm: Alarm, from: Long): Long {
        val now = Calendar.getInstance().apply { timeInMillis = from }
        val triggerCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, alarm.hour)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val isWorkdayType = (alarm.repeatDays and HolidayRepository.REPEAT_WORKDAY) != 0
        val isNonWorkdayType = (alarm.repeatDays and HolidayRepository.REPEAT_NON_WORKDAY) != 0
        val isBeforeRest = (alarm.repeatDays and HolidayRepository.REPEAT_BEFORE_REST) != 0
        val isNthWorkday = (alarm.repeatDays and HolidayRepository.REPEAT_NTH_WORKDAY) != 0
        val isShiftType = (alarm.repeatDays and HolidayRepository.REPEAT_SHIFT) != 0
        val isWorkdayNotBefore = (alarm.repeatDays and HolidayRepository.REPEAT_WORKDAY_NOT_BEFORE) != 0
        val hasDayMask = (alarm.repeatDays and 0x7F) != 0
        val offset = if (alarm.repeatOffset > 0) alarm.repeatOffset else 1

        // If alarm time has passed today, start checking from tomorrow. A loop rather than a single
        // step: `from` can be a whole day ahead of the calendar the search starts from - an alarm
        // just after midnight, skipped from its reminder the previous evening - and one step would
        // land back on the occurrence being skipped.
        while (triggerCal.timeInMillis <= now.timeInMillis) {
            triggerCal.add(Calendar.DAY_OF_MONTH, 1)
            triggerCal.set(Calendar.HOUR_OF_DAY, alarm.hour)
            triggerCal.set(Calendar.MINUTE, alarm.minute)
            triggerCal.set(Calendar.SECOND, 0)
        }

        if (alarm.repeatDays != 0) {
            var attempts = 0
            val needsHoliday = isWorkdayType || isNonWorkdayType || isBeforeRest || isNthWorkday || isShiftType || isWorkdayNotBefore
            val maxAttempts = if (needsHoliday) 60 else 8
            while (attempts < maxAttempts) {
                val matches = when {
                    isWorkdayType -> holidayRepo.isWorkday(triggerCal)
                    isNonWorkdayType -> !holidayRepo.isWorkday(triggerCal)
                    isBeforeRest -> holidayRepo.isBeforeRestDay(triggerCal, offset)
                    isNthWorkday -> holidayRepo.isNthWorkday(triggerCal, offset)
                    isShiftType -> holidayRepo.isShiftWorkday(triggerCal,
                        HolidayRepository.shiftWorkDays(offset), HolidayRepository.shiftRestDays(offset))
                    isWorkdayNotBefore -> holidayRepo.isWorkdayNotBeforeRest(triggerCal)
                    hasDayMask -> {
                        val dow = triggerCal.get(Calendar.DAY_OF_WEEK)
                        isDayEnabled(alarm.repeatDays, dow)
                    }
                    else -> true
                }
                if (matches) break
                triggerCal.add(Calendar.DAY_OF_MONTH, 1)
                triggerCal.set(Calendar.HOUR_OF_DAY, alarm.hour)
                triggerCal.set(Calendar.MINUTE, alarm.minute)
                triggerCal.set(Calendar.SECOND, 0)
                attempts++
            }
        }
        return triggerCal.timeInMillis
    }

    private fun isDayEnabled(repeatDays: Int, dayOfWeek: Int): Boolean {
        val bit = when (dayOfWeek) {
            Calendar.SUNDAY -> 0
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> -1
        }
        return bit >= 0 && ((repeatDays shr bit) and 1) == 1
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_ALARM_LABEL = "alarm_label"
        const val EXTRA_SNOOZE = "snooze"
        const val EXTRA_SNOOZE_COUNT = "snooze_count"

        /** One-off snooze length picked on the ringing screen; falls back to the alarm's own. */
        const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
        const val EXTRA_PRE_ALARM = "pre_alarm"
        const val EXTRA_FADE_IN = "fade_in"
        const val EXTRA_RINGTONE_URI = "ringtone_uri"
        const val EXTRA_VIBRATE = "vibrate"
        const val PRE_ALARM_OFFSET = 10000
        const val SNOOZE_OFFSET = 20000
        const val SHOW_INTENT_REQUEST_CODE = 10001
        const val MAX_SNOOZE_COUNT = 3

        /**
         * Re-schedule alarm after firing (called from AlarmReceiver).
         *
         * [skipCurrent] means the user dismissed the reminder for the *upcoming* occurrence and
         * wants that one occurrence skipped - the alarm has not rung yet, so re-arming "next from
         * now" would compute the very occurrence being skipped. It only applies to repeating alarms;
         * a one-time alarm has no next occurrence to move on to.
         */
        suspend fun rescheduleAfterFiring(context: Context, alarmId: Long, skipCurrent: Boolean = false) {
            val dao = AlarmDatabase.getInstance(context).alarmDao()
            val alarm = dao.getById(alarmId) ?: return
            if (alarm.deleteAfterRing) {
                dao.delete(alarm)
                AlarmNotifications.cancelSnoozeHint(context, alarmId)
                AlarmNotifications.cancelPreAlarmHint(context, alarmId)
                return
            }
            val scheduler = AlarmScheduler(context)
            if (scheduler.hasRepeat(alarm)) {
                // also schedules the pre-alarm either way
                if (skipCurrent) scheduler.scheduleAfterSkipping(alarm)
                else scheduler.schedule(alarm)
            } else {
                dao.update(alarm.copy(enabled = false))
                scheduler.cancelPreAlarm(alarmId)
            }
        }

        /**
         * Re-arm every enabled alarm. Called on app start: AlarmManager drops an app's alarms when
         * it is force-stopped or rebuilt (and some OEM cleaners do the same), which otherwise left
         * every alarm silently dead until the user toggled it off and on again. Idempotent - an
         * equal PendingIntent simply replaces the pending alarm.
         */
        suspend fun rescheduleAll(context: Context) {
            val dao = AlarmDatabase.getInstance(context).alarmDao()
            val scheduler = AlarmScheduler(context)
            dao.getAllOnce().filter { it.enabled }.forEach { scheduler.schedule(it) }
        }
    }
}
