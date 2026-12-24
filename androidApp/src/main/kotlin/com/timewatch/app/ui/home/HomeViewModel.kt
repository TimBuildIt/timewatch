package com.timewatch.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timewatch.app.AppContainer
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.runAction
import com.timewatch.app.ui.tickerFlow
import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

data class ClientGroup(val clientId: String?, val worked: Duration, val amountCents: Long?, val items: List<EntryItem>)

data class HomeUiState(
    val loaded: Boolean = false,
    val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    val running: TimeEntry? = null,
    val currentWorked: Duration = Duration.ZERO,
    val currentBreaks: Duration = Duration.ZERO,
    val currentPause: Duration = Duration.ZERO,
    val today: Duration = Duration.ZERO,
    val week: Duration = Duration.ZERO,
    val year: Duration = Duration.ZERO,
    val todayEntries: List<EntryItem> = emptyList(),
    /** Today's entries grouped by client (no client last), with each client's total for today. */
    val todayGroups: List<ClientGroup> = emptyList(),
    /** Client/project/task/rate shown in the selectors: the running entry's, or what the next punch-in will use. */
    val work: WorkSelection = WorkSelection.NONE,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.timeEntries
    /** The active company: switching it on Home switches everything here. */
    private val accountId get() = container.activeAccountId.value
    private val savedWork = MutableStateFlow(container.settings.loadWork(accountId))
    private val catalog = container.activeAccountId.flatMapLatest { container.catalog.observe(it) }

    init {
        container.activeAccountId.onEach { savedWork.value = container.settings.loadWork(it) }.launchIn(viewModelScope)
    }

    // Ticks once a second only while the Home screen is visible, so nothing runs in the background.
    private val now = tickerFlow().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val entries = combine(now, container.settings.settings, container.activeAccountId) { instant, _, account -> container.periods.dateOf(instant) to account }
        .distinctUntilChanged()
        .flatMapLatest { (date, account) ->
            val periods = container.periods
            // From the start of the week (for weekly overtime) or the year, whichever is earlier.
            val week = periods.week(date)
            val year = periods.year(date)
            val range = TimeRange(minOf(week.start, year.start), maxOf(week.end, year.end))
            repo.observeRange(account, range).map { date to it }
        }

    // ---- The three totals can be swiped back to earlier days / weeks / years (0 = now).
    // Each box steps on its own: [day, week, year] steps back from now.
    private val shiftState = MutableStateFlow(listOf(0, 0, 0))
    val shift: StateFlow<List<Int>> = shiftState
    fun shiftBy(box: Int, n: Int) { shiftState.value = shiftState.value.toMutableList().also { it[box] = (it[box] + n).coerceAtMost(0) } }
    fun resetShift() { shiftState.value = listOf(0, 0, 0) }

    /** The totals [shift] steps back: that day, that week, that year. Null while showing now. */
    val shifted: StateFlow<ShiftedTotals?> = combine(shiftState, container.activeAccountId, container.settings.settings) { s, a, _ -> s to a }
        .flatMapLatest { (s, account) ->
            if (s.all { it == 0 }) kotlinx.coroutines.flow.flowOf(null) else {
                val periods = container.periods
                val today = periods.dateOf(Clock.System.now())
                val day = today.plus(s[0], DateTimeUnit.DAY)
                val weekStart = periods.weekStart(today.plus(s[1], DateTimeUnit.WEEK))
                val year = today.year + s[2]
                val yearStart = LocalDate(year, 1, 1)
                val from = minOf(day, weekStart, yearStart)
                val to = maxOf(day.plus(1, DateTimeUnit.DAY), weekStart.plus(1, DateTimeUnit.WEEK), LocalDate(year + 1, 1, 1))
                combine(repo.observeRange(account, periods.dates(from, to)), catalog) { list, cat ->
                    val sheet = Timesheet(list, periods, Clock.System.now(), cat::rate)
                    ShiftedTotals(
                        day, weekStart, year,
                        sheet.worked(day, day.plus(1, DateTimeUnit.DAY)),
                        sheet.worked(weekStart, weekStart.plus(1, DateTimeUnit.WEEK)),
                        sheet.worked(yearStart, LocalDate(year + 1, 1, 1)),
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val state: StateFlow<HomeUiState> = combine(now, entries, savedWork, catalog) { now, (date, list), saved, catalog ->
        buildState(now, date, list, saved, catalog)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    private fun buildState(now: Instant, date: LocalDate, list: List<TimeEntry>, saved: WorkSelection, catalog: Catalog): HomeUiState {
        val periods = container.periods
        val sheet = Timesheet(list, periods, now, catalog::rate)
        val tomorrow = date.plus(1, DateTimeUnit.DAY)
        val weekStart = periods.weekStart(date)
        val running = list.firstOrNull { it.isRunning }
        return HomeUiState(
            loaded = true,
            timeZone = periods.timeZone,
            running = running,
            currentWorked = running?.worked(now) ?: Duration.ZERO,
            currentBreaks = running?.paused(now) ?: Duration.ZERO,
            currentPause = running?.currentPauseElapsed(now) ?: Duration.ZERO,
            today = sheet.worked(date, tomorrow),
            week = sheet.worked(weekStart, weekStart.plus(1, DateTimeUnit.WEEK)),
            year = sheet.worked(LocalDate(date.year, 1, 1), LocalDate(date.year + 1, 1, 1)),
            todayEntries = sheet.entries(date, tomorrow).sortedByDescending { it.start }.map { EntryItem.of(it, sheet) },
            todayGroups = sheet.entries(date, tomorrow).groupBy { it.work.clientId }.map { (clientId, list) ->
                val mine = { e: TimeEntry -> e.work.clientId == clientId }
                ClientGroup(
                    clientId,
                    sheet.worked(date, tomorrow, mine),
                    sheet.amount(date, tomorrow, mine),
                    list.sortedByDescending { it.start }.map { EntryItem.of(it, sheet) },
                )
            }.sortedWith(compareBy<ClientGroup> { it.clientId == null }.thenBy { catalog.client(it.clientId)?.name?.lowercase() }),
            work = running?.work ?: catalog.withoutDeleted(saved),
        )
    }

    /** What new time goes to: the last choice, without anything deleted or combined away since. */
    private suspend fun usable(work: WorkSelection): WorkSelection = container.catalog.observe(accountId).first().withoutDeleted(work)

    fun punchIn() = act { repo.punchIn(accountId, work = usable(savedWork.value)) }

    /** "Started at": punch in at an earlier time today. */
    fun punchInAt(time: LocalTime) = act { repo.punchIn(accountId, todayAt(time), usable(savedWork.value)) }

    /** Change the selectors. Applies to the running entry, and is remembered for the next punch-in. */
    fun setWork(work: WorkSelection) {
        savedWork.value = work
        container.settings.saveWork(accountId, work)
        act { repo.updateRunningWork(accountId, work) }
    }

    /** Punch out now, or at [time] today ("Stopped at"). [onStopped] gets the finished entry. */
    fun punchOut(time: LocalTime? = null, onStopped: (TimeEntry) -> Unit = {}) {
        viewModelScope.launch {
            var stopped: TimeEntry? = null
            container.runAction {
                val running = repo.running(accountId) ?: throw TimeTrackingException("You're not punched in.")
                val id = running.id
                // Just after midnight "Stopped at 11 PM" means last night, if the timer was running then.
                val at = time?.let(::todayAt)?.let { today ->
                    val yesterday = today - kotlin.time.Duration.parse("24h")
                    if (today > Clock.System.now() && yesterday >= running.start) yesterday else today
                }
                repo.punchOut(accountId, at)
                stopped = repo.entry(id)
            }
            stopped?.let(onStopped)
        }
    }

    /** Swipe "Resume": punch in now on the same client, project, task and rate as [entry]. */
    fun resume(entry: TimeEntry) = act {
        val work = usable(entry.work)
        savedWork.value = work
        container.settings.saveWork(accountId, work)
        repo.punchIn(accountId, work = work)
    }

    fun togglePause() = act {
        val running = repo.running(accountId) ?: throw TimeTrackingException("Punch in before starting a break.")
        if (running.isPaused) repo.endPause(accountId) else repo.startPause(accountId)
    }

    /** [time] on today's calendar date. */
    private fun todayAt(time: LocalTime): Instant {
        val tz = container.periods.timeZone
        val today = Clock.System.now().toLocalDateTime(tz).date
        return LocalDateTime(today, time).toInstant(tz)
    }

    private fun act(block: suspend () -> Unit) {
        viewModelScope.launch { container.runAction(block) }
    }
}

/** Home's totals for an earlier day, week and year (swiped back). */
data class ShiftedTotals(
    val day: LocalDate,
    val weekStart: LocalDate,
    val year: Int,
    val dayWorked: kotlin.time.Duration,
    val weekWorked: kotlin.time.Duration,
    val yearWorked: kotlin.time.Duration,
)
