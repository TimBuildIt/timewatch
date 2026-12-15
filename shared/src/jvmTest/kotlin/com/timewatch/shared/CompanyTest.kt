package com.timewatch.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.CatalogRepository
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.data.createTimewatchDatabase
import com.timewatch.shared.model.mergeCatalogs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CompanyTest {
    private val now = Instant.parse("2026-12-15T18:00:00Z")
    private val clock = object : Clock { override fun now() = now }
    private val db = createTimewatchDatabase(JdbcSqliteDriver.IN_MEMORY)
    private val accounts = AccountRepository(db, clock)
    private val catalog = CatalogRepository(db, clock)
    private val entries = TimeEntryRepository(db, clock)
    private val first = accounts.ensureDefaultAccount().id

    @Test
    fun companiesKeepTheirOwnClients() = runTest {
        val second = accounts.add("Second Co")
        catalog.addClient(first, "Acme")
        catalog.addClient(second, "Beta")
        assertEquals(listOf("Acme"), catalog.observe(first).first().activeClients.map { it.name })
        assertEquals(listOf("Beta"), catalog.observe(second).first().activeClients.map { it.name })
        val merged = mergeCatalogs(listOf(catalog.observe(first).first(), catalog.observe(second).first()))
        assertEquals(setOf("Acme", "Beta"), merged.activeClients.map { it.name }.toSet())
    }

    @Test
    fun namesAreUniqueAndRequired() = runTest {
        accounts.add("Second Co")
        assertFailsWith<TimeTrackingException> { accounts.add(" second co ") }
        assertFailsWith<TimeTrackingException> { accounts.add("  ") }
        accounts.rename(first, "Main")
        assertEquals(listOf("Main", "Second Co"), accounts.observe().first().map { it.displayName })
    }

    @Test
    fun cantRemoveLastOrRunningCompany() = runTest {
        assertFailsWith<TimeTrackingException> { accounts.delete(first) }
        val second = accounts.add("Second Co")
        entries.punchIn(second)
        assertFailsWith<TimeTrackingException> { accounts.delete(second) }
        entries.punchOut(second)
        accounts.delete(second)
        assertTrue(accounts.activeAccounts().none { it.id == second })
    }
}
