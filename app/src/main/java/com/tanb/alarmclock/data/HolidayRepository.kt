package com.tanb.alarmclock.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

class HolidayRepository(private val context: Context) {
    private val dao = AlarmDatabase.getInstance(context).holidayDao()

    suspend fun syncIfNeeded() {
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        val currentYearStart = "$currentYear-01-01"
        val hasCurrentData = dao.getByDate(currentYearStart) != null
        val nextYearStart = "${currentYear + 1}-01-01"
        val hasNextData = dao.getByDate(nextYearStart) != null
        if (hasCurrentData && hasNextData) return
        sync()
    }

    /** Fetch holiday data and return human-readable per-source log lines. */
    suspend fun sync(): List<String> = withContext(Dispatchers.IO) {
        val logs = mutableListOf<String>()
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        listOf(currentYear, currentYear + 1).forEach { year ->
            logs += fetchYear(year)
        }
        val total = dao.count()
        logs += "数据库共 $total 条记录"
        logs
    }

    private suspend fun fetchYear(year: Int): List<String> {
        val logs = mutableListOf<String>()
        // Primary: holiday-cn via jsDelivr CDN
        val primaryUrl = "https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/$year.json"
        val primaryResult = tryFetch(primaryUrl) { jsonStr -> parseHolidayCnFormat(jsonStr, year) }
        logs += "CDN$year: $primaryResult"
        if (!primaryResult.startsWith("成功")) {
            val fallbackUrl = "https://api.apisbo.com/holidays/year/$year"
            logs += "apisbo$year: ${tryFetch(fallbackUrl) { jsonStr -> parseApisboFormat(jsonStr, year) }}"
        }
        return logs
    }

    /** Fetch and parse a URL, returning a short result description (e.g. "成功 解析 23 条"). */
    private suspend fun tryFetch(urlStr: String, parser: suspend (String) -> Int): String {
        return try {
            val url = URL(urlStr)
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
                setRequestProperty("Accept", "application/json")
                instanceFollowRedirects = true
                useCaches = false
            }
            val code = connection.responseCode
            if (code != 200) {
                connection.disconnect()
                return "HTTP $code"
            }
            val jsonStr = BufferedReader(InputStreamReader(connection.inputStream, "UTF-8")).readText()
            connection.disconnect()
            val count = parser(jsonStr)
            if (count < 0) "解析失败" else "成功 解析 $count 条"
        } catch (e: Exception) {
            android.util.Log.e(TAG, "tryFetch: $urlStr failed: ${e.javaClass.simpleName} - ${e.message}")
            "${e.javaClass.simpleName}(${e.message?.take(80)})"
        }
    }

    /** Parse holiday-cn format: { days: [{ date, isOffDay, name }] }, return inserted count or -1. */
    private suspend fun parseHolidayCnFormat(jsonStr: String, year: Int): Int {
        val json = JSONObject(jsonStr)
        val days = json.optJSONArray("days") ?: return -1
        if (days.length() == 0) return -1
        val holidays = mutableListOf<HolidayInfo>()
        for (i in 0 until days.length()) {
            val entry = days.getJSONObject(i)
            holidays.add(HolidayInfo(
                date = entry.getString("date"),
                isHoliday = entry.getBoolean("isOffDay"),
                name = entry.optString("name", "")
            ))
        }
        dao.insertAll(holidays)
        holidayCache = null
        return holidays.size
    }

    /** Parse apisbo format: { data: [{ date, name, type }] }, return inserted count or -1. */
    private suspend fun parseApisboFormat(jsonStr: String, year: Int): Int {
        val json = JSONObject(jsonStr)
        if (json.optInt("code", -1) != 0) return -1
        val data = json.optJSONArray("data") ?: return -1
        if (data.length() == 0) return -1
        val holidays = mutableListOf<HolidayInfo>()
        for (i in 0 until data.length()) {
            val entry = data.getJSONObject(i)
            holidays.add(HolidayInfo(
                date = entry.getString("date"),
                isHoliday = entry.getString("type") == "holiday",
                name = entry.optString("name", "")
            ))
        }
        dao.insertAll(holidays)
        holidayCache = null
        return holidays.size
    }

    suspend fun isWorkday(date: Calendar): Boolean {
        val info = getCachedHoliday(dateKey(date))
        if (info != null) return !info

        val dow = date.get(Calendar.DAY_OF_WEEK)
        return dow != Calendar.SUNDAY && dow != Calendar.SATURDAY
    }

    /** Load holidays into memory on first use, then serve lookups from the cache. */
    private suspend fun getCachedHoliday(dateStr: String): Boolean? {
        holidayCache?.let { return it[dateStr] }
        val cache = dao.getAll().associate { it.date to it.isHoliday }
        holidayCache = cache
        return cache[dateStr]
    }

    private fun dateKey(date: Calendar): String =
        "%04d-%02d-%02d".format(
            date.get(Calendar.YEAR),
            date.get(Calendar.MONTH) + 1,
            date.get(Calendar.DAY_OF_MONTH)
        )

    /**
     * Check if [date] is a workday that is N days before a non-workday.
     *   N=1: the last workday before rest days (e.g. Friday before weekend)
     *   N=2: 2 days before rest days (e.g. Thursday if Sat is rest)
     */
    suspend fun isBeforeRestDay(date: Calendar, n: Int): Boolean {
        if (!isWorkday(date)) return false
        val checkDay = date.clone() as Calendar
        for (i in 1..n) {
            checkDay.add(Calendar.DAY_OF_MONTH, 1)
            if (!isWorkday(checkDay)) return true
        }
        return false
    }

    /**
     * Check if [date] is the last day of a rest period: a non-workday whose next day is a workday.
     * Covers ordinary Sundays, weekends shifted by 调休, and the final day of statutory holidays.
     */
    suspend fun isLastRestDay(date: Calendar): Boolean {
        if (isWorkday(date)) return false
        val nextDay = date.clone() as Calendar
        nextDay.add(Calendar.DAY_OF_MONTH, 1)
        return isWorkday(nextDay)
    }

    /**
     * Check if [date] is the Nth consecutive workday after a non-workday period.
     *   N=1: first workday back (e.g. Monday, or first day after holiday)
     *   N=2: second workday, etc.
     */
    suspend fun isNthWorkday(date: Calendar, n: Int): Boolean {
        if (!isWorkday(date)) return false
        if (n <= 0) return false
        val checkDay = date.clone() as Calendar
        for (i in 1 until n) {
            checkDay.add(Calendar.DAY_OF_MONTH, -1)
            if (!isWorkday(checkDay)) return false
        }
        // Verify the previous day (n-th back) is NOT a workday
        checkDay.add(Calendar.DAY_OF_MONTH, -1)
        return !isWorkday(checkDay)
    }

    /**
     * Check if [date] is a workday in a shift cycle (上N休M).
     *
     * Day counting goes through [LocalDate.toEpochDay] rather than dividing epoch millis by
     * 86400000: with a DST-observing timezone the two are not the same and the cycle slipped a day
     * around the transition. An unpicked shift preset (workDays/restDays both 0) has no cycle to
     * divide by, so it simply never matches.
     */
    fun isShiftWorkday(date: Calendar, workDays: Int, restDays: Int): Boolean {
        if (workDays <= 0 || restDays <= 0) return false
        val cycle = workDays + restDays
        val epochDay = date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() - SHIFT_EPOCH_DAY
        val dayInCycle = (epochDay % cycle).toInt().let { if (it < 0) it + cycle else it }
        return dayInCycle < workDays
    }

    /**
     * Check if [date] is a workday AND NOT the day before a rest day.
     * Use case: "go to gym every workday except the day before a holiday"
     */
    suspend fun isWorkdayNotBeforeRest(date: Calendar): Boolean {
        return isWorkday(date) && !isBeforeRestDay(date, 1)
    }

    suspend fun getCurrentYearCount(): Int {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val list = dao.getByDateRange("$year-01-01", "$year-12-31")
        return list.size
    }

    suspend fun getHolidayInfo(dateStr: String): HolidayInfo? = dao.getByDate(dateStr)

    companion object {
        private const val TAG = "HolidayRepo"

        /** 2024-01-01 as an epoch day: fixed reference point for the shift cycle. */
        private val SHIFT_EPOCH_DAY = LocalDate.of(2024, 1, 1).toEpochDay()

        // Shared across all instances so a sync in one place invalidates the cache everywhere.
        @Volatile
        private var holidayCache: Map<String, Boolean>? = null

        const val REPEAT_WORKDAY = 128       // bit 7:  工作日
        const val REPEAT_NON_WORKDAY = 256   // bit 8:  非工作日
        const val REPEAT_BEFORE_REST = 512   // bit 9:  非工作日前N天
        const val REPEAT_NTH_WORKDAY = 1024  // bit 10: 工作日第N天
        const val REPEAT_SHIFT = 2048        // bit 11: 轮班制
        const val REPEAT_WORKDAY_NOT_BEFORE = 4096 // bit 12: 工作日(不含节前一天)

        /** Pack shift pattern into repeatOffset: workDays * 16 + restDays */
        fun packShift(workDays: Int, restDays: Int): Int = workDays * 16 + restDays
        fun shiftWorkDays(offset: Int): Int = offset / 16
        fun shiftRestDays(offset: Int): Int = offset % 16
    }
}
