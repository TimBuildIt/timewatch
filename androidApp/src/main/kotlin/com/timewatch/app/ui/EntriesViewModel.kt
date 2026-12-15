package com.timewatch.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timewatch.app.AppContainer
import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.pay.Timesheet
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.time.Periods
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

/** Read entries for any range and edit them. Used by Records, Calendar, Statistics and Invoices. */
class EntriesViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.timeEntries
    private val accountId = container.accountId

    val periods: Periods get() = container.periods
    val settings get() = container.settings.settings

    fun observe(range: TimeRange): Flow<List<TimeEntry>> = repo.observeRange(accountId, range)

    fun timesheet(entries: List<TimeEntry>, now: Instant, catalog: Catalog) = Timesheet(entries, periods, now, catalog::rate)

    fun save(
        existingId: String?,
        start: Instant,
        end: Instant?,
        note: String,
        work: WorkSelection,
        status: BillingStatus,
        onSaved: () -> Unit,
    ) {
        viewModelScope.launch {
            val ok = container.runAction {
                if (existingId == null) {
                    val id = repo.addEntry(accountId, start, end ?: throw TimeTrackingException("Please enter an end time."), note, work)
                    if (status != BillingStatus.Unbilled) repo.setBillingStatus(listOf(id), status)
                } else {
                    repo.updateEntry(existingId, start, end, note, work, status)
                }
            }
            if (ok) onSaved()
        }
    }

    /** Mark entries (e.g. everything on an invoice) as invoiced or paid. */
    fun setBillingStatus(ids: Collection<String>, status: BillingStatus) {
        viewModelScope.launch {
            if (container.runAction { repo.setBillingStatus(ids, status) }) {
                container.showMessage("${ids.size} ${if (ids.size == 1) "entry" else "entries"} marked ${status.label.lowercase()}")
            }
        }
    }

    fun delete(id: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            if (container.runAction { repo.deleteEntry(id) }) {
                container.showMessage("Entry deleted")
                onDeleted()
            }
        }
    }
}
