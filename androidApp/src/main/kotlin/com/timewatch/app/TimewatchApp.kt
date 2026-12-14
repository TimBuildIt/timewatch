package com.timewatch.app

import android.app.Application
import android.content.Context
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.createTimewatchDatabase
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
    }
}

/** Manual dependency wiring. Small enough that a DI framework isn't worth it yet. */
class AppContainer(context: Context) {
    private val database = createTimewatchDatabase(context)
    val accounts = AccountRepository(database)
    val timeEntries = TimeEntryRepository(database, ioContext = Dispatchers.IO)

    /** The account all entries are recorded under until multiple company servers are supported. */
    val accountId: String by lazy { accounts.ensureDefaultAccount().id }

    /** Re-read every time so a time-zone change on the phone is picked up. */
    val periods: Periods get() = Periods(TimeZone.currentSystemDefault())

    /** Short user-facing messages (errors, confirmations) shown as snackbars. */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<String> = _messages
    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }
}
