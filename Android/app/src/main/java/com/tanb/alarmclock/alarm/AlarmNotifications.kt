package com.tanb.alarmclock.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.tanb.alarmclock.MainActivity
import com.tanb.alarmclock.R
import com.tanb.alarmclock.data.Alarm
import com.tanb.alarmclock.ui.AlarmRingingActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Builds the ringing-alarm notification.
 *
 * [AlarmReceiver] posts it the moment the alarm fires and [AlarmService] then adopts the same
 * notification as its foreground-service notification. Publishing through the service alone is
 * not enough: on Android 12+ the system may defer foreground-service notifications (up to ~10s),
 * which delayed both the shade entry and the full-screen intent it carries.
 */
object AlarmNotifications {
    const val CHANNEL_ID = "alarm_channel"
    const val NOTIFICATION_ID = 1

    private const val SNOOZE_CHANNEL_ID = "snooze_channel"
    const val PRE_ALARM_CHANNEL_ID = "pre_alarm_channel"

    private const val SNOOZE_NOTIFICATION_BASE = 30000
    private const val PRE_ALARM_NOTIFICATION_BASE = 20000

    // The ringing notification is a single instance, so its own request codes need no per-alarm space.
    private const val FULL_SCREEN_REQUEST_CODE = 1001
    private const val DISMISS_REQUEST_CODE = 1002
    private const val SNOOZE_REQUEST_CODE = 1004
    private const val OPEN_APP_REQUEST_CODE = 1005

    // Reminder notifications exist once per alarm, so every one of their request codes is offset by
    // the alarm id. Sharing a code would make the PendingIntents compare equal and FLAG_UPDATE_CURRENT
    // would then rewrite the extras of all of them at once: the 取消 button of one alarm's hint would
    // end up acting on whichever alarm was posted last.
    private const val CANCEL_SNOOZE_REQUEST_BASE = 31000
    private const val PRE_ALARM_DISMISS_REQUEST_BASE = 32000
    private const val PRE_ALARM_CANCEL_REQUEST_BASE = 33000

    /** Per-alarm id so one alarm's snooze hint never replaces another's. */
    fun snoozeNotificationId(alarmId: Long): Int = SNOOZE_NOTIFICATION_BASE + alarmId.toInt()

    /** Per-alarm id so one alarm's pre-alarm reminder never replaces another's. */
    fun preAlarmNotificationId(alarmId: Long): Int = PRE_ALARM_NOTIFICATION_BASE + alarmId.toInt()

    /** Create the channel early so the user can configure it before the first alarm. */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "闹钟提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "闹钟响起时显示"
            setSound(null, null)
            enableVibration(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Low-importance channel: a snooze hint must neither buzz nor pop up. */
    private fun ensureSnoozeChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            SNOOZE_CHANNEL_ID,
            "贪睡提醒",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "贪睡后到再次响铃之间的提示"
            setSound(null, null)
            enableVibration(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Shade hint shown while a snoozed alarm waits to ring again. */
    fun showSnoozeHint(context: Context, alarm: Alarm) {
        ensureSnoozeChannel(context)
        context.getSystemService(NotificationManager::class.java)
            .notify(snoozeNotificationId(alarm.id), buildSnoozed(context, alarm))
    }

    fun cancelSnoozeHint(context: Context, alarmId: Long) {
        if (alarmId < 0) return
        context.getSystemService(NotificationManager::class.java)
            .cancel(snoozeNotificationId(alarmId))
    }

    /** Shade reminder posted 30 minutes before a repeating alarm rings. */
    fun showPreAlarm(context: Context, alarmId: Long, label: String) {
        ensurePreAlarmChannel(context)

        // Tapping the notification only clears it; the upcoming alarm itself stays scheduled.
        val dismissPending = PendingIntent.getBroadcast(
            context, PRE_ALARM_DISMISS_REQUEST_BASE + alarmId.toInt(),
            Intent(context, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_DISMISS_PRE_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Skip this upcoming occurrence, keeping the alarm's repeat rule intact.
        val cancelPending = PendingIntent.getBroadcast(
            context, PRE_ALARM_CANCEL_REQUEST_BASE + alarmId.toInt(),
            Intent(context, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_CANCEL_UPCOMING
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Buttons go inside a custom content view: addAction() buttons stay hidden while the
        // notification is collapsed and only appear after the user expands it.
        val content = RemoteViews(context.packageName, R.layout.notification_reminder).apply {
            setTextViewText(R.id.text, "「${label.ifEmpty { "闹钟" }}」将在 30 分钟后响铃")
            setOnClickPendingIntent(R.id.btn_cancel, cancelPending)
        }

        val notification = NotificationCompat.Builder(context, PRE_ALARM_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            // Title/text stay for accessibility and ranking even though the custom view replaces them.
            .setContentTitle("闹钟即将响起")
            .setContentText("「${label.ifEmpty { "闹钟" }}」将在 30 分钟后响铃")
            .setContentIntent(dismissPending)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .setCustomContentView(content)
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(preAlarmNotificationId(alarmId), notification)
    }

    fun cancelPreAlarmHint(context: Context, alarmId: Long) {
        if (alarmId < 0) return
        context.getSystemService(NotificationManager::class.java)
            .cancel(preAlarmNotificationId(alarmId))
    }

    private fun ensurePreAlarmChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            PRE_ALARM_CHANNEL_ID, "闹钟提前提醒", NotificationManager.IMPORTANCE_HIGH
        ).apply { description = "闹钟响起前提醒" }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildSnoozed(context: Context, alarm: Alarm): Notification {
        // Cancel button — drops the pending snooze, the alarm's regular schedule stays untouched.
        val cancelPending = PendingIntent.getBroadcast(
            context, CANCEL_SNOOZE_REQUEST_BASE + alarm.id.toInt(),
            Intent(context, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_CANCEL_SNOOZE
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = if (alarm.label.isBlank()) "闹钟已贪睡" else "「${alarm.label}」已贪睡"
        val ringAt = System.currentTimeMillis() + alarm.snoozeMinutes * 60 * 1000L
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ringAt))
        val text = "${alarm.snoozeMinutes} 分钟后（$timeStr）再次响铃"

        val content = RemoteViews(context.packageName, R.layout.notification_reminder).apply {
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.text, text)
            setTextViewText(R.id.btn_cancel, "取消")
            setOnClickPendingIntent(R.id.btn_cancel, cancelPending)
        }

        return NotificationCompat.Builder(context, SNOOZE_CHANNEL_ID)
            // Title/text stay for accessibility and ranking even though the custom view replaces them.
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, OPEN_APP_REQUEST_CODE,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            // Ongoing: swiping it away would look like cancelling the snooze, which it is not.
            .setOngoing(true)
            .setShowWhen(false)
            .setCustomContentView(content)
            .build()
    }

    fun buildRinging(context: Context, alarmId: Long, label: String, snoozeCount: Int = 0): Notification {
        // Full-screen intent to launch ringing activity (shown on lock screen)
        val ringIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, label)
            putExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, snoozeCount)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val fullScreenPending = PendingIntent.getActivity(
            context, FULL_SCREEN_REQUEST_CODE, ringIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Dismiss action — stops alarm service
        val dismissIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_STOP
        }
        val dismissPending = PendingIntent.getService(
            context, DISMISS_REQUEST_CODE, dismissIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Snooze action — stop ringing and reschedule
        val snoozeIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_SNOOZE
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_SNOOZE_COUNT, snoozeCount)
        }
        val snoozePending = PendingIntent.getService(
            context, SNOOZE_REQUEST_CODE, snoozeIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Buttons go inside a custom content view: addAction() buttons stay hidden while the
        // notification is collapsed and only appear after the user expands it.
        val content = RemoteViews(context.packageName, R.layout.notification_alarm).apply {
            setTextViewText(R.id.text, label.ifEmpty { "闹钟响了" })
            setOnClickPendingIntent(R.id.btn_dismiss, dismissPending)
            setOnClickPendingIntent(R.id.btn_snooze, snoozePending)
        }

        return NotificationCompat.Builder(context, CHANNEL_ID)
            // Title/text stay for accessibility and ranking even though the custom view replaces them.
            .setContentTitle("闹钟")
            .setContentText(label.ifEmpty { "闹钟响了" })
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setCategory(Notification.CATEGORY_ALARM)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCustomContentView(content)
            .build()
    }
}
