package com.timewatch.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.AppContainer
import com.timewatch.app.TimewatchApp

@Composable
private fun container(): AppContainer = (LocalContext.current.applicationContext as TimewatchApp).container

/**
 * "Company: Acme ▾" filter for the combined screens (Records, Statistics, Invoices). Shown only when
 * more than one company is visible. [allowAll] false (screens that work on one company's data, like
 * Clients or a new invoice) leaves out "All companies" and shows the working company.
 */
@Composable
fun CompanyFilterChip(allowAll: Boolean = true) {
    val container = container()
    val companies by container.visibleCompanies.collectAsStateWithLifecycle()
    if (companies.size < 2) return
    val filter by container.companyFilter.collectAsStateWithLifecycle()
    val working by container.workingAccountId.collectAsStateWithLifecycle()
    FilterMenuChip(
        title = "Company",
        options = companies.map { PickerOption(it.id, it.displayName) },
        selectedId = if (allowAll) filter else working,
        onSelect = container::setCompanyFilter,
        allLabel = if (allowAll) "All companies" else null,
    )
}

/** Home's company switcher: where the timer and new entries go. Locked while the timer runs. */
@Composable
fun ActiveCompanyChip(timerRunning: Boolean) {
    val container = container()
    val companies by container.visibleCompanies.collectAsStateWithLifecycle()
    if (companies.size < 2) return
    val active by container.activeAccountId.collectAsStateWithLifecycle()
    FilterMenuChip(
        title = "Company",
        options = companies.map { PickerOption(it.id, it.displayName) },
        selectedId = active,
        onSelect = { id ->
            when {
                id == null || id == active -> Unit
                timerRunning -> container.showMessage("Stop the timer before switching company.")
                else -> container.setActiveCompany(id)
            }
        },
        allLabel = null,
    )
}
