package com.example.batterysavingloationtracker.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * UI state of the tracker. Persisted fields are restored from SharedPreferences.
 */
data class TrackerUiState(
    val enabled: Boolean = false,
    val intervalMinutes: Int = 60,
    val nextRunAt: Long = 0L,
    val pendingUnlock: Boolean = false,
    val running: Boolean = false,
    val lastRunAt: Long = 0L,
    val lastResult: String = "",
    val lastStatus: String = "Noch nicht ausgeführt",
    val logs: List<String> = emptyList()
)

/**
 * Small persisted store. SharedPreferences is enough for the few values and keeps the app dependency-free.
 */
object TrackerRepository {
    private const val PREFS_NAME = "tracker_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_INTERVAL = "interval_minutes"
    private const val KEY_NEXT_RUN = "next_run_at"
    private const val KEY_PENDING_UNLOCK = "pending_unlock"
    private const val KEY_LAST_RUN = "last_run_at"
    private const val KEY_LAST_RESULT = "last_result"
    private const val KEY_LAST_STATUS = "last_status"
    private const val KEY_LOGS = "logs"
    private const val KEY_LOC_TOUCHED = "location_touched"
    private const val KEY_LOC_TOUCHED_AT = "location_touched_at"
    private const val MAX_LOG_LINES = 80

    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(TrackerUiState())
    val state: StateFlow<TrackerUiState> = _state.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (this::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val logs = (prefs.getString(KEY_LOGS, "") ?: "").split('\n').filter { it.isNotBlank() }
        _state.value = TrackerUiState(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            intervalMinutes = prefs.getInt(KEY_INTERVAL, 60),
            nextRunAt = prefs.getLong(KEY_NEXT_RUN, 0L),
            pendingUnlock = prefs.getBoolean(KEY_PENDING_UNLOCK, false),
            running = false,
            lastRunAt = prefs.getLong(KEY_LAST_RUN, 0L),
            lastResult = prefs.getString(KEY_LAST_RESULT, "") ?: "",
            lastStatus = prefs.getString(KEY_LAST_STATUS, "Noch nicht ausgeführt") ?: "Noch nicht ausgeführt",
            logs = logs
        )
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.value = _state.value.copy(enabled = enabled)
    }

    @Synchronized
    fun setInterval(minutes: Int) {
        prefs.edit().putInt(KEY_INTERVAL, minutes).apply()
        _state.value = _state.value.copy(intervalMinutes = minutes)
    }

    @Synchronized
    fun setNextRunAt(atMillis: Long) {
        prefs.edit().putLong(KEY_NEXT_RUN, atMillis).apply()
        _state.value = _state.value.copy(nextRunAt = atMillis)
    }

    @Synchronized
    fun setPendingUnlock(pending: Boolean) {
        prefs.edit().putBoolean(KEY_PENDING_UNLOCK, pending).apply()
        _state.value = _state.value.copy(pendingUnlock = pending)
    }

    @Synchronized
    fun setRunning(running: Boolean) {
        _state.value = _state.value.copy(running = running)
    }

    @Synchronized
    fun setStatus(text: String) {
        prefs.edit().putString(KEY_LAST_STATUS, text).apply()
        _state.value = _state.value.copy(lastStatus = text)
    }

    @Synchronized
    fun setLastRun(atMillis: Long, result: String) {
        prefs.edit()
            .putLong(KEY_LAST_RUN, atMillis)
            .putString(KEY_LAST_RESULT, result)
            .apply()
        _state.value = _state.value.copy(lastRunAt = atMillis, lastResult = result)
    }

    @Synchronized
    fun addLog(line: String) {
        if (!this::prefs.isInitialized) return
        val stamp = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(Date())
        val newLine = "$stamp  $line"
        val logs = (_state.value.logs + newLine).takeLast(MAX_LOG_LINES)
        prefs.edit().putString(KEY_LOGS, logs.joinToString("\n")).apply()
        _state.value = _state.value.copy(logs = logs)
    }

    @Synchronized
    fun clearLogs() {
        prefs.edit().putString(KEY_LOGS, "").apply()
        _state.value = _state.value.copy(logs = emptyList())
    }

    @Synchronized
    fun markLocationTouched(atMillis: Long) {
        prefs.edit()
            .putBoolean(KEY_LOC_TOUCHED, true)
            .putLong(KEY_LOC_TOUCHED_AT, atMillis)
            .apply()
    }

    @Synchronized
    fun clearLocationTouched() {
        prefs.edit()
            .putBoolean(KEY_LOC_TOUCHED, false)
            .putLong(KEY_LOC_TOUCHED_AT, 0L)
            .apply()
    }

    @Synchronized
    fun isLocationTouched(): Boolean =
        this::prefs.isInitialized && prefs.getBoolean(KEY_LOC_TOUCHED, false)

    @Synchronized
    fun locationTouchedAt(): Long =
        if (this::prefs.isInitialized) prefs.getLong(KEY_LOC_TOUCHED_AT, 0L) else 0L
}
