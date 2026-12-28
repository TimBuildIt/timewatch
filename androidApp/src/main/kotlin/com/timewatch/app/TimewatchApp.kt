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
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.InvoiceTemplate
import com.timewatch.shared.model.ServerAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
    /** Entries picked on the calendar to put on a new invoice (opens the invoice builder). */
    val invoiceRequests = kotlinx.coroutines.flow.MutableStateFlow<InvoiceRequest?>(null)

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Every company on this device (at least one). */
    val companies: StateFlow<List<ServerAccount>> = run {
        accounts.ensureDefaultAccount()
        accounts.observe().map { it.ifEmpty { listOf(accounts.ensureDefaultAccount()) } }
            .stateIn(appScope, SharingStarted.Eagerly, accounts.activeAccounts())
    }

    private val templateStore = com.timewatch.shared.data.InvoiceTemplateRepository(database, ioContext = Dispatchers.IO)

    /** Each company's invoice template, by account id. */
    val invoiceTemplates: StateFlow<Map<String, InvoiceTemplate>> = run {
        templateStore.fillMissing { settings.sharedInvoiceTemplate(context) }
        templateStore.observe().stateIn(appScope, SharingStarted.Eagerly, templateStore.all())
    }

    // One writer, so quick typing is saved in order and finishes even when the screen closes.
    private val templateEdits = kotlinx.coroutines.channels.Channel<Pair<String, InvoiceTemplate>>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        .also { edits ->
            appScope.launch {
                for ((accountId, template) in edits) {
                    try {
                        templateStore.save(accountId, template)
                    } catch (e: android.database.SQLException) {
                        android.util.Log.e("Timewatch", "Template save failed", e)
                        showMessage("Couldn't save the invoice settings: ${e.message}")
                    }
                }
            }
        }

    fun saveInvoiceTemplate(accountId: String, template: InvoiceTemplate) {
        templateEdits.trySend(accountId to template)
    }

    private fun visibleOf(list: List<ServerAccount>, s: AppSettings) = list.filter { it.id !in s.hiddenAccounts }.ifEmpty { list.take(1) }
    private fun activeOf(list: List<ServerAccount>, s: AppSettings): String {
        val visible = visibleOf(list, s)
        return visible.firstOrNull { it.id == s.activeAccountId }?.id ?: visible.first().id
    }
    private fun filterOf(list: List<ServerAccount>, s: AppSettings) = s.companyFilter?.takeIf { id -> visibleOf(list, s).any { it.id == id } }

    private fun <T> derived(pick: (List<ServerAccount>, AppSettings) -> T): StateFlow<T> =
        combine(companies, settings.settings, pick).stateIn(appScope, SharingStarted.Eagerly, pick(companies.value, settings.settings.value))

    /** Companies not hidden in Backup & restore › Companies. */
    val visibleCompanies: StateFlow<List<ServerAccount>> = derived(::visibleOf)

    /** The company the timer and new entries on Home go to. Chosen on Home. */
    val activeAccountId: StateFlow<String> = derived(::activeOf)

    /** The company picked in the filter on Records, Statistics, Clients and Invoices; null = all shown. */
    val companyFilter: StateFlow<String?> = derived(::filterOf)

    /** Companies whose data the combined screens show: the filtered one, or every shown company. */
    val scopeIds: StateFlow<List<String>> = derived { list, s -> filterOf(list, s)?.let(::listOf) ?: visibleOf(list, s).map { it.id } }

    /** The single company that screens editing one company's data use (Clients, new invoice, new entries). */
    val workingAccountId: StateFlow<String> = derived { list, s -> filterOf(list, s) ?: activeOf(list, s) }

    /** The active company's id: where the timer runs. */
    val accountId: String get() = activeAccountId.value

    fun setActiveCompany(id: String) = settings.update { it.copy(activeAccountId = id) }
    fun setCompanyFilter(id: String?) = settings.update { it.copy(companyFilter = id) }
    fun companyName(id: String?): String = companies.value.firstOrNull { it.id == id }?.displayName ?: "Unknown company"

    /** The running entry in any company (switching company is blocked while one runs, so there is at most one). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val runningAnywhere: kotlinx.coroutines.flow.Flow<com.timewatch.shared.model.TimeEntry?> = companies.flatMapLatest { list ->
        combine(list.map { timeEntries.observeRunning(it.id) }) { all -> all.firstOrNull { it != null } }
    }

    suspend fun runningEntry(): com.timewatch.shared.model.TimeEntry? = companies.value.firstNotNullOfOrNull { timeEntries.running(it.id) }

    /** Invoices of the companies shown together (filter or every shown company), newest first as each list comes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun scopedInvoices(): kotlinx.coroutines.flow.Flow<List<com.timewatch.shared.model.Invoice>> = scopeIds.flatMapLatest { ids ->
        if (ids.size == 1) invoices.observe(ids.first())
        else combine(ids.map { invoices.observe(it) }) { lists -> lists.flatMap { it }.sortedByDescending { it.issuedOn } }
    }

    /** Invoices of the working company (Clients' per-client figures). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun workingInvoices(): kotlinx.coroutines.flow.Flow<List<com.timewatch.shared.model.Invoice>> = workingAccountId.flatMapLatest { invoices.observe(it) }

    /** Each company's clients, projects, tasks and rates, by account id. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val catalogs: StateFlow<Map<String, Catalog>> = companies.flatMapLatest { list ->
        combine(list.map { a -> catalog.observe(a.id).map { a.id to it } }) { it.toMap() }
    }.stateIn(appScope, SharingStarted.Eagerly, emptyMap())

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

/** A new invoice for these entries: the builder starts on their dates and, when they share one, their client. */
data class InvoiceRequest(
    val entryIds: List<String>,
    val clientId: String?,
    val from: kotlinx.datetime.LocalDate,
    val to: kotlinx.datetime.LocalDate,
)
