package com.timewatch.app

import com.timewatch.shared.model.ContactInfo
import com.timewatch.shared.model.InvoiceTemplate
import com.timewatch.shared.model.LogoImage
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

/** What swiping an entry on the Home screen does. */
enum class SwipeAction(val label: String) {
    None("Nothing"),
    Delete("Delete"),
    Resume("Resume (punch in on the same work)"),
    MarkPaid("Mark paid"),
    MarkUnbilled("Mark not invoiced"),
    MarkInvoiced("Mark invoiced"),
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
    /** Dark mode uses true black (for OLED screens). Applies whenever dark mode is on, including Follow phone. */
    val pureBlack: Boolean = false,
    /** Seasonal looks (Christmas: from the 4th Sunday before Christmas to Dec 31). */
    val holidayThemes: Boolean = true,
    /** Phone calendars whose events the calendar does not show (by the phone's calendar id). New ones show. */
    val hiddenCalendars: Set<String> = emptySet(),
    /** Whether the calendar-events offer has popped up once on its own (the first visit to the calendar). */
    val calendarOffered: Boolean = false,
    // Units
    val currency: String = "$",
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    /** When a working day begins, e.g. 04:00 so night work counts toward the previous day. */
    val dayStart: LocalTime = LocalTime(0, 0),
    val daySplit: DaySplit = DaySplit.AtBoundary,
    val clock: ClockFormat = ClockFormat.System,
    // Timer
    // Home screen entries
    val swipeLeft: SwipeAction = SwipeAction.Delete,
    val swipeRight: SwipeAction = SwipeAction.Resume,
    // Invoices
    val confirmInvoice: Boolean = true,
    /** Show a notification with Pause and Stop while the timer runs. */
    val timerNotification: Boolean = true,
    // Companies
    /** The company the timer and new entries go to (null until first chosen: the first company). */
    val activeAccountId: String? = null,
    /** Companies left out of every screen. */
    val hiddenAccounts: Set<String> = emptySet(),
    /** Company shown on Records, Statistics, Clients and Invoices; null = all shown companies. */
    // About
    /** Look for a new version when the app opens, at most once a day. */
    val checkUpdates: Boolean = true,
    val companyFilter: String? = null,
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
            .putBoolean("pureBlack", next.pureBlack)
            .putBoolean("holidayThemes", next.holidayThemes)
            .putStringSet("hiddenCalendars", next.hiddenCalendars)
            .putBoolean("calendarOffered", next.calendarOffered)
            .putString("currency", next.currency)
            .putString("firstDayOfWeek", next.firstDayOfWeek.name)
            .putInt("dayStartMinutes", next.dayStart.hour * 60 + next.dayStart.minute)
            .putString("daySplit", next.daySplit.name)
            .putString("clock", next.clock.name)
            .putString("swipeLeft", next.swipeLeft.name)
            .putString("swipeRight", next.swipeRight.name)
            .putBoolean("confirmInvoice", next.confirmInvoice)
            .putBoolean("timerNotification", next.timerNotification)
            .putString("activeAccountId", next.activeAccountId)
            .putStringSet("hiddenAccounts", next.hiddenAccounts)
            .putString("companyFilter", next.companyFilter)
            .putBoolean("checkUpdates", next.checkUpdates)
            .apply()
        _settings.value = next
    }

    private fun read(): AppSettings {
        val dayStart = prefs.getInt("dayStartMinutes", 0).coerceIn(0, 24 * 60 - 1)
        return AppSettings(
            colors = enumOr(prefs.getString("colors", null), ColorSource.App),
            darkMode = enumOr(prefs.getString("darkMode", null), DarkMode.System),
            pureBlack = prefs.getBoolean("pureBlack", false),
            holidayThemes = prefs.getBoolean("holidayThemes", true),
            hiddenCalendars = prefs.getStringSet("hiddenCalendars", null)?.toSet().orEmpty(),
            calendarOffered = prefs.getBoolean("calendarOffered", false),
            currency = prefs.getString("currency", null) ?: "$",
            firstDayOfWeek = enumOr(prefs.getString("firstDayOfWeek", null), DayOfWeek.MONDAY),
            dayStart = LocalTime(dayStart / 60, dayStart % 60),
            daySplit = enumOr(prefs.getString("daySplit", null), DaySplit.AtBoundary),
            clock = enumOr(prefs.getString("clock", null), ClockFormat.System),
            swipeLeft = enumOr(prefs.getString("swipeLeft", null), SwipeAction.Delete),
            swipeRight = enumOr(prefs.getString("swipeRight", null), SwipeAction.Resume),
            confirmInvoice = prefs.getBoolean("confirmInvoice", true),
            timerNotification = prefs.getBoolean("timerNotification", true),
            activeAccountId = prefs.getString("activeAccountId", null),
            hiddenAccounts = prefs.getStringSet("hiddenAccounts", null)?.toSet().orEmpty(),
            companyFilter = prefs.getString("companyFilter", null),
            checkUpdates = prefs.getBoolean("checkUpdates", true),
        )
    }

    /**
     * The one template every company shared up to 1.1.1. Never written any more; companies without a
     * template of their own (after updating, or in an older backup) start from it.
     */
    fun sharedInvoiceTemplate(context: Context): InvoiceTemplate {
        val logoFile = java.io.File(context.filesDir, "invoice_logo.png")
        val logo = try {
            if (prefs.getBoolean("hasLogo", false) && logoFile.exists()) LogoImage(logoFile.readBytes()) else null
        } catch (e: java.io.IOException) {
            android.util.Log.e("Timewatch", "Old logo couldn't be read", e)
            null
        }
        return InvoiceTemplate(
            name = prefs.getString("businessName", null).orEmpty(),
            contact = ContactInfo(
                prefs.getString("businessAddress", null).orEmpty(),
                prefs.getString("businessPhone", null).orEmpty(),
                prefs.getString("businessEmail", null).orEmpty(),
            ),
            logo = logo,
            printLogo = prefs.getBoolean("printLogo", true),
            logoPosition = enumOr(prefs.getString("logoPosition", null), com.timewatch.shared.report.LogoPosition.Left),
            columns = InvoiceTemplate.parseColumns(prefs.getString("invoiceColumns", null)),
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
