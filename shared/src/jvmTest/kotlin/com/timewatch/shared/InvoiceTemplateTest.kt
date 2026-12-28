package com.timewatch.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.InvoiceTemplateRepository
import com.timewatch.shared.data.createTimewatchDatabase
import com.timewatch.shared.model.ContactInfo
import com.timewatch.shared.model.InvoiceTemplate
import com.timewatch.shared.model.LogoImage
import com.timewatch.shared.report.InvoiceColumn
import com.timewatch.shared.report.LogoPosition
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InvoiceTemplateTest {
    private val db = createTimewatchDatabase(JdbcSqliteDriver.IN_MEMORY)
    private val accounts = AccountRepository(db)
    private val templates = InvoiceTemplateRepository(db)
    private val first = accounts.ensureDefaultAccount().id
    private val old = InvoiceTemplate(
        "Tim Builds", ContactInfo("12 Main St", "555", "a@b.c"), LogoImage(byteArrayOf(1, 2, 3)), false, LogoPosition.Above,
        listOf(InvoiceColumn.Hours to true) + InvoiceTemplate.defaultColumns().filter { it.first != InvoiceColumn.Hours },
    )

    @Test
    fun companiesFromBeforeKeepTheSharedTemplate() = runTest {
        templates.fillMissing { old }
        assertEquals(old, templates.observe().first()[first])
        // Only once: a later start doesn't undo edits.
        templates.save(first, old.copy(name = "Changed"))
        templates.fillMissing { error("nothing is missing") }
        assertEquals("Changed", templates.all()[first]?.name)
    }

    @Test
    fun eachCompanyHasItsOwn() = runTest {
        templates.fillMissing { old }
        val second = accounts.add("Control Associates")
        templates.fillMissing { old }
        // A new company starts with its own name, not another company's details.
        assertEquals(InvoiceTemplate("Control Associates"), templates.all()[second])
        templates.save(second, InvoiceTemplate("Control Associates", ContactInfo(address = "9 Oak Ave")))
        assertEquals(old, templates.all()[first])
        assertEquals("9 Oak Ave", templates.all()[second]?.contact?.address)
        assertNull(templates.all()[second]?.logo)
    }

    @Test
    fun wipingKeepsTemplates() = runTest {
        templates.fillMissing { old }
        db.wipeQueries.wipeAll()
        assertEquals(old, templates.all()[first])
    }
}
