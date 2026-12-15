package com.timewatch.app.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.timewatch.app.AppContainer
import com.timewatch.app.TimewatchApp
import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.pay.Timesheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Composable
inline fun <reified VM : ViewModel> appViewModel(noinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as TimewatchApp).container
    return viewModel { create(container) }
}

/** Emits the current time, aligned to whole [period]s. Only runs while collected. */
fun tickerFlow(period: Duration = 1.seconds): Flow<Instant> = flow {
    while (true) {
        val now = Clock.System.now()
        emit(now)
        val periodMs = period.inWholeMilliseconds
        delay((periodMs - now.toEpochMilliseconds() % periodMs).milliseconds)
    }
}

/** Current time for screens that only need coarse updates. */
@Composable
fun rememberNow(period: Duration = 30.seconds): State<Instant> =
    produceState(Clock.System.now()) { tickerFlow(period).collect { value = it } }

val LocalDateSaver = Saver<LocalDate, String>(save = { it.toString() }, restore = { LocalDate.parse(it) })

/** A row in an entry list: the entry plus durations and amount computed at a point in time. */
data class EntryItem(val entry: TimeEntry, val worked: Duration, val breaks: Duration, val amountCents: Long?) {
    companion object {
        /** [timesheet] supplies the amount including overtime. */
        fun of(entry: TimeEntry, timesheet: Timesheet) = EntryItem(
            entry,
            entry.worked(timesheet.now),
            entry.paused(timesheet.now),
            timesheet.entryAmount(entry.id),
        )
    }
}

/**
 * Runs a data change and reports failure to the user. Validation errors show their message;
 * unexpected errors are logged and shown — never silently dropped.
 */
suspend fun AppContainer.runAction(block: suspend () -> Unit): Boolean = try {
    block()
    true
} catch (e: CancellationException) {
    throw e
} catch (e: TimeTrackingException) {
    showMessage(e.message ?: "That isn't possible.")
    false
} catch (e: Exception) {
    Log.e("Timewatch", "Action failed", e)
    showMessage("Couldn't save: ${e.message ?: e::class.simpleName}")
    false
}
