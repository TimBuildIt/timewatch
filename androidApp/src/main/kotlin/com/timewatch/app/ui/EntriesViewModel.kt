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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant

/** Read entries for any range and edit them. Used by Records, Calendar, Statistics and Invoices. */
class EntriesViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.timeEntries

    val periods: Periods get() = container.periods
    val settings get() = container.settings.settings

    /** Entries of the companies shown together (the company filter, or every shown company). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(range: TimeRange): Flow<List<TimeEntry>> = container.scopeIds.flatMapLatest { ids -> observeAccounts(ids, range) }

    /** Entries of one company ([accountId]): an invoice being edited. */
    fun observeAccount(accountId: String, range: TimeRange): Flow<List<TimeEntry>> = observeAccounts(listOf(accountId), range)

    /** Entries of the working company only (one company's invoice). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeWorking(range: TimeRange): Flow<List<TimeEntry>> = container.workingAccountId.flatMapLatest { observeAccounts(listOf(it), range) }

    private fun observeAccounts(ids: List<String>, range: TimeRange): Flow<List<TimeEntry>> =
        if (ids.size == 1) repo.observeRange(ids.first(), range)
        else combine(ids.map { repo.observeRange(it, range) }) { lists -> lists.flatMap { it }.sortedBy { it.start } }

    /** The company new entries go to on screens other than Home. */
    val workingAccountId: String get() = container.workingAccountId.value

    fun timesheet(entries: List<TimeEntry>, now: Instant, catalog: Catalog) = Timesheet(entries, periods, now, catalog::rate)

    fun save(
        /** The entry's company (for a new entry, where it goes). */
        accountId: String,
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
