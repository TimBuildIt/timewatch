package com.timewatch.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timewatch.app.AppContainer
import com.timewatch.shared.data.BulkEdit
import com.timewatch.shared.data.Mileage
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
        breakMinutes: Int,
        mileage: Mileage,
        /** False: check for overlaps first and call [onOverlap] instead of saving when there is one. */
        allowOverlap: Boolean,
        onOverlap: (TimeEntry) -> Unit,
        onSaved: () -> Unit,
    ) {
        viewModelScope.launch {
            var overlap: TimeEntry? = null
            val ok = container.runAction {
                if (!allowOverlap) {
                    overlap = repo.findOverlap(accountId, start, end, existingId)
                    if (overlap != null) return@runAction
                }
                if (existingId == null) {
                    repo.addEntry(
                        accountId, start, end ?: throw TimeTrackingException("Please enter an end time."), note, work, breakMinutes,
                        mileage = mileage, allowOverlap = true,
                    )
                } else {
                    repo.updateEntry(existingId, start, end, note, work, null, breakMinutes, mileage, allowOverlap = true)
                }
            }
            overlap?.let { onOverlap(it); return@launch }
            if (ok) onSaved()
        }
    }

    suspend fun invoice(id: String) = container.invoices.get(id)

    /** Mark entries as not invoiced, invoiced or paid. */
    fun setBillingStatus(ids: Collection<String>, status: BillingStatus, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            if (container.runAction { repo.setBillingStatus(ids, status) }) {
                container.showMessage("${plural(ids.size)} marked ${status.label.lowercase()}")
                onDone()
            }
        }
    }

    /** Change several entries; fields left unchanged in [edit] stay as they are on each entry. */
    fun bulkEdit(ids: Collection<String>, edit: BulkEdit, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            if (container.runAction { repo.bulkEdit(ids, edit) }) {
                container.showMessage("${plural(ids.size)} changed")
                onDone()
            }
        }
    }

    fun delete(id: String, onDeleted: () -> Unit) = deleteAll(listOf(id), onDeleted)

    fun deleteAll(ids: Collection<String>, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            if (container.runAction { repo.deleteEntries(ids) }) {
                container.showMessage("${plural(ids.size)} deleted")
                onDeleted()
            }
        }
    }

    private fun plural(n: Int) = if (n == 1) "1 entry" else "$n entries"
}
