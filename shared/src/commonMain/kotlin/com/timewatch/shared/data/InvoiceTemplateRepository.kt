package com.timewatch.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.timewatch.shared.db.Invoice_template
import com.timewatch.shared.db.TimewatchDatabase
import com.timewatch.shared.model.ContactInfo
import com.timewatch.shared.model.InvoiceTemplate
import com.timewatch.shared.model.LogoImage
import com.timewatch.shared.report.LogoPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlin.coroutines.CoroutineContext

/** Each company's invoice template, by account id. */
class InvoiceTemplateRepository(
    private val db: TimewatchDatabase,
    private val clock: Clock = Clock.System,
    private val ioContext: CoroutineContext = Dispatchers.Default,
) {
    private val queries get() = db.invoiceTemplateQueries

    fun all(): Map<String, InvoiceTemplate> = queries.selectAll().executeAsList().associate { it.account_id to it.toModel() }

    fun observe(): Flow<Map<String, InvoiceTemplate>> =
        queries.selectAll().asFlow().mapToList(ioContext).map { rows -> rows.associate { it.account_id to it.toModel() } }

    /**
     * Gives every company that has none yet the template in [from]. Those are companies from before
     * templates were per company (after an update, or in an older backup), which all shared one.
     */
    fun fillMissing(from: () -> InvoiceTemplate) = db.transaction {
        val missing = queries.accountsWithout().executeAsList()
        if (missing.isNotEmpty()) {
            val template = from()
            missing.forEach { write(it, template) }
        }
    }

    suspend fun save(accountId: String, template: InvoiceTemplate) = withContext(ioContext) {
        db.transaction { write(accountId, template) }
    }

    private fun write(accountId: String, t: InvoiceTemplate) {
        val now = clock.now().toEpochMilliseconds()
        queries.insertBlank(accountId, t.name, now)
        queries.update(
            name = t.name, address = t.contact.address, phone = t.contact.phone, email = t.contact.email, logo = t.logo?.png,
            printLogo = if (t.printLogo) 1 else 0, logoPosition = t.logoPosition.name,
            columns = InvoiceTemplate.formatColumns(t.columns), now = now, accountId = accountId,
        )
    }

    private fun Invoice_template.toModel() = InvoiceTemplate(
        name = name,
        contact = ContactInfo(address, phone, email),
        logo = logo?.let(::LogoImage),
        printLogo = print_logo != 0L,
        logoPosition = LogoPosition.entries.firstOrNull { it.name == logo_position } ?: LogoPosition.Left,
        columns = InvoiceTemplate.parseColumns(columns),
    )
}
