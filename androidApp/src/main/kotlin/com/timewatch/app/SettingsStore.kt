package com.timewatch.app

import android.content.Context
import com.timewatch.shared.model.WorkSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.DayOfWeek

enum class ColorSource(val label: String) {
    App("Timewatch colors"),
    Phone("Match phone (Material You)"),
}

enum class DarkMode(val label: String) {
    System("Follow phone"),
    Light("Light"),
    Dark("Dark"),
}

data class AppSettings(
    val colors: ColorSource = ColorSource.App,
    val darkMode: DarkMode = DarkMode.System,
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    val currency: String = "$",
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
            .putString("firstDayOfWeek", next.firstDayOfWeek.name)
            .putString("currency", next.currency)
            .apply()
        _settings.value = next
    }

    private fun read() = AppSettings(
        colors = enumOr(prefs.getString("colors", null), ColorSource.App),
        darkMode = enumOr(prefs.getString("darkMode", null), DarkMode.System),
        firstDayOfWeek = enumOr(prefs.getString("firstDayOfWeek", null), DayOfWeek.MONDAY),
        currency = prefs.getString("currency", null) ?: "$",
    )

    fun loadWork(accountId: String) = WorkSelection(
        clientId = prefs.getString("work.$accountId.client", null),
        projectId = prefs.getString("work.$accountId.project", null),
        taskId = prefs.getString("work.$accountId.task", null),
        rateId = prefs.getString("work.$accountId.rate", null),
    )

    fun saveWork(accountId: String, work: WorkSelection) {
        prefs.edit()
            .putString("work.$accountId.client", work.clientId)
            .putString("work.$accountId.project", work.projectId)
            .putString("work.$accountId.task", work.taskId)
            .putString("work.$accountId.rate", work.rateId)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
