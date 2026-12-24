package com.timewatch.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timewatch.app.AppContainer
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.money.RateInput
import com.timewatch.shared.money.MileageInput
import com.timewatch.shared.model.TaxInput
import com.timewatch.shared.model.mergeCatalogs
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Clients, projects, tasks and rates: read them and add/edit/delete them. */
class CatalogViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.catalog
    /** Where adds and edits go unless a call names another company: the working company. */
    private val accountId get() = container.workingAccountId.value

    /** Each company's own catalog, by account id. */
    val catalogs: StateFlow<Map<String, Catalog>> = container.catalogs

    /** The companies shown together (filter or all shown), merged for looking up names and rates. */
    val catalog: StateFlow<Catalog> = combine(container.catalogs, container.scopeIds) { all, ids -> mergeCatalogs(ids.mapNotNull(all::get)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Catalog())

    /** The working company's catalog (Clients, new invoice, new entries). */
    val working: StateFlow<Catalog> = combine(container.catalogs, container.workingAccountId) { all, id -> all[id] ?: Catalog() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Catalog())

    /** The active company's catalog (Home). */
    val active: StateFlow<Catalog> = combine(container.catalogs, container.activeAccountId) { all, id -> all[id] ?: Catalog() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Catalog())

    fun addClient(name: String, defaultRateId: String? = null, account: String? = null, onAdded: (String) -> Unit = {}) =
        run({ repo.addClient(account ?: accountId, name, defaultRateId) }, onAdded)

    fun updateClient(
        id: String, name: String, defaultRateId: String?, contact: com.timewatch.shared.model.ContactInfo? = null,
        clientRate: com.timewatch.shared.data.ClientRateEdit? = null, onDone: () -> Unit = {},
    ) = run({ repo.updateClient(accountId, id, name, defaultRateId, contact, clientRate) }, { onDone() })

    /** Saves a client's name and details, then its default rate. */
    fun saveClient(id: String, name: String, contact: com.timewatch.shared.model.ContactInfo, rate: com.timewatch.shared.data.ItemRateEdit, applyTo: com.timewatch.shared.data.ApplyRateTo? = null, onDone: () -> Unit = {}) =
        run({
            repo.updateClientDetails(accountId, id, name, contact)
            repo.setItemRate(accountId, com.timewatch.shared.data.CatalogKind.Client, id, rate)
            applyTo?.let { repo.applyItemRate(accountId, com.timewatch.shared.data.CatalogKind.Client, id, it) }
        }, { onDone() })

    fun saveProject(id: String, name: String, clientId: String?, rate: com.timewatch.shared.data.ItemRateEdit, applyTo: com.timewatch.shared.data.ApplyRateTo? = null, onDone: () -> Unit = {}) =
        run({
            repo.updateProjectDetails(accountId, id, name, clientId)
            repo.setItemRate(accountId, com.timewatch.shared.data.CatalogKind.Project, id, rate)
            applyTo?.let { repo.applyItemRate(accountId, com.timewatch.shared.data.CatalogKind.Project, id, it) }
        }, { onDone() })

    fun saveTask(id: String, name: String, projectId: String?, rate: com.timewatch.shared.data.ItemRateEdit, applyTo: com.timewatch.shared.data.ApplyRateTo? = null, onDone: () -> Unit = {}) =
        run({
            repo.updateTask(accountId, id, name, projectId)
            repo.setItemRate(accountId, com.timewatch.shared.data.CatalogKind.Task, id, rate)
            applyTo?.let { repo.applyItemRate(accountId, com.timewatch.shared.data.CatalogKind.Task, id, it) }
        }, { onDone() })

    fun setArchived(kind: com.timewatch.shared.data.CatalogKind, ids: Collection<String>, archived: Boolean) =
        run({ repo.setArchived(kind, ids, archived) }, {})

    fun combine(kind: com.timewatch.shared.data.CatalogKind, keepId: String, others: Collection<String>, onDone: () -> Unit = {}) =
        run({ repo.combine(accountId, kind, keepId, others) }, { onDone() })

    fun convert(kind: com.timewatch.shared.data.CatalogKind, ids: Collection<String>, to: com.timewatch.shared.data.CatalogKind, parentId: String?, onDone: () -> Unit = {}) =
        run({ repo.convert(accountId, kind, ids, to, parentId) }, { onDone() })

    fun deleteClient(id: String) = run({ repo.deleteClient(accountId, id) }, {})

    fun addProject(name: String, clientId: String?, defaultRateId: String? = null, account: String? = null, onAdded: (String) -> Unit = {}) =
        run({ repo.addProject(account ?: accountId, name, clientId, defaultRateId) }, onAdded)

    fun updateProject(id: String, name: String, clientId: String?, defaultRateId: String?, onDone: () -> Unit = {}) =
        run({ repo.updateProject(accountId, id, name, clientId, defaultRateId) }, { onDone() })

    fun deleteProject(id: String) = run({ repo.deleteProject(id) }, {})

    fun addTask(name: String, projectId: String?, account: String? = null, onAdded: (String) -> Unit = {}) =
        run({ repo.addTask(account ?: accountId, name, projectId) }, onAdded)

    fun updateTask(id: String, name: String, projectId: String?, onDone: () -> Unit = {}) =
        run({ repo.updateTask(accountId, id, name, projectId) }, { onDone() })

    fun deleteTask(id: String) = run({ repo.deleteTask(id) }, {})

    fun addRate(input: RateInput, overtime: Overtime = Overtime.NONE, account: String? = null, onAdded: (String) -> Unit = {}) =
        run({ repo.addRate(account ?: accountId, input.name, input.hourlyCents, overtime) }, onAdded)

    fun updateRate(id: String, input: RateInput, overtime: Overtime, applyTo: com.timewatch.shared.data.ApplyRateTo?, onDone: () -> Unit = {}) =
        run({ repo.updateRate(id, input.name, input.hourlyCents, overtime, applyTo = applyTo) }, { onDone() })

    /** Unpaid entries recorded with [rateId] — what "apply to existing entries" would change. */
    suspend fun unpaidEntriesWithRate(rateId: String): Long = container.timeEntries.unpaidCountForRate(rateId)

    fun deleteRate(id: String) = run({ repo.deleteRate(id) }, {})

    fun addMileageRate(input: MileageInput, account: String? = null, onAdded: (String) -> Unit = {}) =
        run({ repo.addMileageRate(account ?: accountId, input.name, input.millsPerMile) }, onAdded)

    fun updateMileageRate(id: String, input: MileageInput, applyToExisting: Boolean, onDone: () -> Unit = {}) =
        run({ repo.updateMileageRate(id, input.name, input.millsPerMile, applyToExisting) }, { onDone() })

    suspend fun unpaidEntriesWithMileageRate(rateId: String): Long = container.timeEntries.unpaidCountForMileageRate(rateId)

    fun deleteMileageRate(id: String) = run({ repo.deleteMileageRate(id) }, {})

    fun addTaxRate(input: TaxInput, account: String? = null, onAdded: (String) -> Unit = {}) =
        run({ repo.addTaxRate(account ?: accountId, input.name, input.percentThousandths) }, onAdded)

    fun updateTaxRate(id: String, input: TaxInput, onDone: () -> Unit = {}) =
        run({ repo.updateTaxRate(id, input.name, input.percentThousandths) }, { onDone() })

    fun deleteTaxRate(id: String) = run({ repo.deleteTaxRate(id) }, {})

    private fun <T> run(action: suspend () -> T, onSuccess: (T) -> Unit) {
        viewModelScope.launch {
            var result: Result<T>? = null
            container.runAction { result = Result.success(action()) }
            result?.getOrNull()?.let(onSuccess)
        }
    }
}
