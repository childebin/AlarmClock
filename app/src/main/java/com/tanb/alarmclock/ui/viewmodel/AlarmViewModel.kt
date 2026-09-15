package com.tanb.alarmclock.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tanb.alarmclock.alarm.AlarmScheduler
import com.tanb.alarmclock.data.Alarm
import com.tanb.alarmclock.data.AlarmDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AlarmViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AlarmDatabase.getInstance(application).alarmDao()
    private val scheduler = AlarmScheduler(application)

    val alarms: StateFlow<List<Alarm>> = dao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _nextTriggerTimes = MutableStateFlow<Map<Long, String>>(emptyMap())
    val nextTriggerTimes: StateFlow<Map<Long, String>> = _nextTriggerTimes

    init {
        // Refresh next trigger times when alarms change
        viewModelScope.launch {
            alarms.collect { alarmList ->
                refreshTriggerTimes(alarmList)
            }
        }
        // Periodic refresh every 60s to keep "x小时后" etc up to date
        viewModelScope.launch {
            while (true) {
                delay(60_000)
                val all = withContext(Dispatchers.IO) { dao.getAllOnce() }
                refreshTriggerTimes(all)
            }
        }
    }

    private suspend fun refreshTriggerTimes(alarms: List<Alarm>) {
        val map = mutableMapOf<Long, String>()
        for (alarm in alarms) {
            if (alarm.enabled) {
                map[alarm.id] = withContext(Dispatchers.IO) {
                    scheduler.getNextTriggerTimeText(alarm)
                }
            } else {
                map[alarm.id] = "已关闭"
            }
        }
        _nextTriggerTimes.value = map
    }

    fun refreshTriggerTimesNow() {
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { dao.getAllOnce() }
            refreshTriggerTimes(all)
        }
    }

    fun save(alarm: Alarm) {
        viewModelScope.launch {
            val id = if (alarm.id == 0L) {
                dao.insert(alarm)
            } else if (dao.update(alarm) > 0) {
                alarm.id
            } else {
                // The row was deleted while the editor was open - insert rather than drop the edit.
                dao.insert(alarm)
            }
            dao.getById(id)?.let { saved ->
                // Clear the previous schedule first: without this a pre-alarm set by the old version
                // of the alarm (e.g. before it became a one-time alarm) stayed armed and fired.
                scheduler.cancel(saved)
                scheduler.schedule(saved)
            }
        }
    }

    fun delete(alarm: Alarm) {
        viewModelScope.launch {
            scheduler.cancel(alarm)
            dao.delete(alarm)
        }
    }

    fun toggleEnabled(alarm: Alarm) {
        viewModelScope.launch {
            val updated = alarm.copy(enabled = !alarm.enabled)
            dao.update(updated)
            if (updated.enabled) scheduler.schedule(updated)
            else scheduler.cancel(updated)
        }
    }

    fun toggleAll(enable: Boolean) {
        viewModelScope.launch {
            val all = dao.getAllOnce()
            all.forEach { alarm ->
                if (alarm.enabled != enable) {
                    val updated = alarm.copy(enabled = enable)
                    dao.update(updated)
                    if (enable) scheduler.schedule(updated) else scheduler.cancel(updated)
                }
            }
        }
    }

    fun getById(id: Long, callback: (Alarm?) -> Unit) {
        viewModelScope.launch {
            callback(dao.getById(id))
        }
    }
}
