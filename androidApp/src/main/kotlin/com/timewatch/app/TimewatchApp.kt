package com.timewatch.app

import android.app.Application
import android.content.Context
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.CatalogRepository
import com.timewatch.shared.data.InvoiceRepository
import com.timewatch.shared.importer.TimetrackerImporter
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.LocalDatabase
import com.timewatch.shared.time.Periods
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.datetime.TimeZone

class TimewatchApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        TimerNotifier(this, container).start()
    }
}

/** Manual dependency wiring. Small enough that a DI framework isn't worth it yet. */
class AppContainer(context: Context) {
    /** Kept so backups can snapshot and replace the database file. */
    val localDatabase = LocalDatabase(context, DATABASE_NAME)
    private val database = localDatabase.db
    val settings = SettingsStore(context)
    val accounts = AccountRepository(database)
    val timeEntries = TimeEntryRepository(database, ioContext = Dispatchers.IO, periods = { periods })
    val catalog = CatalogRepository(database, ioContext = Dispatchers.IO)
    val invoices = InvoiceRepository(database, timeEntries, ioContext = Dispatchers.IO)
    val timetrackerImporter = TimetrackerImporter(database)
    val backup = DatabaseBackup(context, this)

    /** Id of an entry the app should open in the editor (set by the notification's Stop & edit). */
    val editRequests = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** The account all entries are recorded under until multiple company servers are supported. */
    val accountId: String by lazy { accounts.ensureDefaultAccount().id }

    /** Re-read every time so time-zone, week-start and day-start changes are picked up. */
    val periods: Periods
        get() = settings.settings.value.let {
            Periods(TimeZone.currentSystemDefault(), it.firstDayOfWeek, it.dayStart, it.daySplit)
        }

    /** Short user-facing messages (errors, confirmations) shown as snackbars. */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<String> = _messages
    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    companion object {
        const val DATABASE_NAME = "timewatch.db"
    }
}
