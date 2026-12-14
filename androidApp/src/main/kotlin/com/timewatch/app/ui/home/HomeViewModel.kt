package com.timewatch.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timewatch.app.AppContainer
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.runAction
import com.timewatch.app.ui.tickerFlow
import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.model.totalWorked
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.time.Duration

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
    /** Client/project/task/rate shown in the selectors: the running entry's, or what the next punch-in will use. */
    val work: WorkSelection = WorkSelection.NONE,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.timeEntries
    private val accountId = container.accountId
    private val savedWork = MutableStateFlow(container.settings.loadWork(accountId))

    // Ticks once a second only while the Home screen is visible, so nothing runs in the background.
    private val now = tickerFlow().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val entries = now
        .map { container.periods.dateOf(it) }
        .distinctUntilChanged()
        .flatMapLatest { date ->
            val periods = container.periods
            val week = periods.week(date)
            val year = periods.year(date)
            val range = TimeRange(minOf(week.start, year.start), maxOf(week.end, year.end))
            repo.observeRange(accountId, range).map { date to it }
        }

    val state: StateFlow<HomeUiState> = combine(now, entries, savedWork) { now, (date, list), saved ->
        buildState(now, date, list, saved)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    private fun buildState(now: Instant, date: LocalDate, list: List<TimeEntry>, saved: WorkSelection): HomeUiState {
        val periods = container.periods
        val todayRange = periods.day(date)
        val running = list.firstOrNull { it.isRunning }
        return HomeUiState(
            loaded = true,
            timeZone = periods.timeZone,
            running = running,
            currentWorked = running?.worked(now) ?: Duration.ZERO,
            currentBreaks = running?.paused(now) ?: Duration.ZERO,
            currentPause = running?.currentPauseElapsed(now) ?: Duration.ZERO,
            today = list.totalWorked(todayRange, now),
            week = list.totalWorked(periods.week(date), now),
            year = list.totalWorked(periods.year(date), now),
            todayEntries = list
                .filter { it.span(now).intersect(todayRange) != null }
                .map { EntryItem.of(it, now) },
            work = running?.work ?: saved,
        )
    }

    fun punchIn() = act { repo.punchIn(accountId, work = savedWork.value) }

    /** "Started at": punch in at an earlier time today. */
    fun punchInAt(time: LocalTime) = act { repo.punchIn(accountId, todayAt(time), savedWork.value) }

    /** Change the selectors. Applies to the running entry, and is remembered for the next punch-in. */
    fun setWork(work: WorkSelection) {
        savedWork.value = work
        container.settings.saveWork(accountId, work)
        act { repo.updateRunningWork(accountId, work) }
    }

    fun punchOut() = act { repo.punchOut(accountId) }

    /** "Stopped at": punch out at an earlier time today. */
    fun punchOutAt(time: LocalTime) = act { repo.punchOut(accountId, todayAt(time)) }

    fun togglePause() = act {
        val running = repo.running(accountId) ?: throw TimeTrackingException("Punch in before starting a break.")
        if (running.isPaused) repo.endPause(accountId) else repo.startPause(accountId)
    }

    private fun todayAt(time: LocalTime): Instant {
        val periods = container.periods
        val today = periods.dateOf(Clock.System.now())
        return LocalDateTime(today, time).toInstant(periods.timeZone)
    }

    private fun act(block: suspend () -> Unit) {
        viewModelScope.launch { container.runAction(block) }
    }
}
