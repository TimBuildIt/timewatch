package com.timewatch.app

import android.content.Context
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.time.DaySplit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

enum class ColorSource(val label: String) {
    App("Timewatch colors"),
    Phone("Match phone (Material You)"),
}

enum class DarkMode(val label: String) {
    System("Follow phone"),
    Light("Light"),
    Dark("Dark"),
}

enum class ClockFormat(val label: String) {
    System("Follow phone"),
    H12("12-hour"),
    H24("24-hour"),
}

data class AppSettings(
    // Appearance
    val colors: ColorSource = ColorSource.App,
    val darkMode: DarkMode = DarkMode.System,
    // Units
    val currency: String = "$",
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    /** When a working day begins, e.g. 04:00 so night work counts toward the previous day. */
    val dayStart: LocalTime = LocalTime(0, 0),
    val daySplit: DaySplit = DaySplit.AtBoundary,
    val clock: ClockFormat = ClockFormat.System,
    // Timer
    val confirmStop: Boolean = false,
    val editAfterStop: Boolean = false,
)

/**
 * Device preferences (look and feel) and the last-used work selection. These are per-device UI
 * choices, so they live in SharedPreferences rather than the synced database.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putString("colors", next.colors.name)
            .putString("darkMode", next.darkMode.name)
            .putString("currency", next.currency)
            .putString("firstDayOfWeek", next.firstDayOfWeek.name)
            .putInt("dayStartMinutes", next.dayStart.hour * 60 + next.dayStart.minute)
            .putString("daySplit", next.daySplit.name)
            .putString("clock", next.clock.name)
            .putBoolean("confirmStop", next.confirmStop)
            .putBoolean("editAfterStop", next.editAfterStop)
            .apply()
        _settings.value = next
    }

    private fun read(): AppSettings {
        val dayStart = prefs.getInt("dayStartMinutes", 0).coerceIn(0, 24 * 60 - 1)
        return AppSettings(
            colors = enumOr(prefs.getString("colors", null), ColorSource.App),
            darkMode = enumOr(prefs.getString("darkMode", null), DarkMode.System),
            currency = prefs.getString("currency", null) ?: "$",
            firstDayOfWeek = enumOr(prefs.getString("firstDayOfWeek", null), DayOfWeek.MONDAY),
            dayStart = LocalTime(dayStart / 60, dayStart % 60),
            daySplit = enumOr(prefs.getString("daySplit", null), DaySplit.AtBoundary),
            clock = enumOr(prefs.getString("clock", null), ClockFormat.System),
            confirmStop = prefs.getBoolean("confirmStop", false),
            editAfterStop = prefs.getBoolean("editAfterStop", false),
        )
    }

    fun loadWork(accountId: String) = WorkSelection(
        clientId = prefs.getString("work.$accountId.client", null),
        projectId = prefs.getString("work.$accountId.project", null),
        taskId = prefs.getString("work.$accountId.task", null),
        rateId = prefs.getString("work.$accountId.rate", null),
    )

    /** [sync] writes before returning (use before the app restarts). */
    fun saveWork(accountId: String, work: WorkSelection, sync: Boolean = false) {
        val editor = prefs.edit()
            .putString("work.$accountId.client", work.clientId)
            .putString("work.$accountId.project", work.projectId)
            .putString("work.$accountId.task", work.taskId)
            .putString("work.$accountId.rate", work.rateId)
        if (sync) editor.commit() else editor.apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
