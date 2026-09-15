package com.tanb.alarmclock.util

import android.content.Context

/** Theme mode: 0=System, 1=Light, 2=Dark */
object ThemePreferences {
    private const val PREFS_NAME = "alarm_settings"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_LAST_SYNC = "last_holiday_sync"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"

    fun getThemeMode(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_THEME, 0)
    }

    fun setThemeMode(context: Context, mode: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_THEME, mode).apply()
    }

    fun getLastSyncTime(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SYNC, "") ?: ""
    }

    fun setLastSyncTime(context: Context, time: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_SYNC, time).apply()
    }

    fun getLastSyncStatus(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SYNC_STATUS, "") ?: ""
    }

    fun setLastSyncStatus(context: Context, status: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_SYNC_STATUS, status).apply()
    }

    const val MODE_SYSTEM = 0
    const val MODE_LIGHT = 1
    const val MODE_DARK = 2
}
