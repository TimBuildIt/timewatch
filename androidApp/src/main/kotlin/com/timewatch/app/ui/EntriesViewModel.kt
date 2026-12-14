package com.timewatch.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timewatch.app.AppContainer
import com.timewatch.shared.model.TimeEntry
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

    fun save(existingId: String?, start: Instant, end: Instant?, note: String, work: WorkSelection, onSaved: () -> Unit) {
        viewModelScope.launch {
            val ok = container.runAction {
                if (existingId == null) {
                    repo.addEntry(accountId, start, end ?: error("End time required"), note, work)
                } else {
                    repo.updateEntry(existingId, start, end, note, work)
                }
            }
            if (ok) onSaved()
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
