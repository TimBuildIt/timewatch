package com.timewatch.shared

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.data.AccountRepository
import com.timewatch.shared.data.TimeEntryRepository
import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.data.createTimewatchDatabase
import com.timewatch.shared.model.WorkSelection
import com.timewatch.shared.time.TimeRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class TimeEntryRepositoryTest {
    private class FakeClock(var now: Instant) : Clock {
        override fun now() = now
        fun advance(d: Duration) { now += d }
    }

    private val clock = FakeClock(Instant.parse("2026-12-14T13:00:00Z"))
    private val db = createTimewatchDatabase(JdbcSqliteDriver.IN_MEMORY)
    private val repo = TimeEntryRepository(db, clock)
    private val account = AccountRepository(db, clock).ensureDefaultAccount().id
    private val everything = TimeRange(Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2030-01-01T00:00:00Z"))

    @Test
    fun punchInPauseResumePunchOut() = runTest {
        repo.punchIn(account)
        clock.advance(2.hours)
        repo.startPause(account)
        clock.advance(30.minutes)
        repo.endPause(account)
        clock.advance(1.hours)
        repo.punchOut(account)

        val entries = repo.observeRange(account, everything).first()
        assertEquals(1, entries.size)
        assertEquals(3.hours, entries[0].worked(clock.now))
        assertEquals(30.minutes, entries[0].paused(clock.now))
        assertNull(repo.running(account))
    }

    @Test
    fun cannotPunchInTwice() = runTest {
        repo.punchIn(account)
        assertFailsWith<TimeTrackingException> { repo.punchIn(account) }
    }

    @Test
    fun startedAtCannotBeInFutureOrOverlap() = runTest {
        assertFailsWith<TimeTrackingException> { repo.punchIn(account, clock.now + 1.hours) }
        repo.addEntry(account, clock.now - 4.hours, clock.now - 2.hours, "")
        assertFailsWith<TimeTrackingException> { repo.punchIn(account, clock.now - 3.hours) }
        repo.punchIn(account, clock.now - 1.hours)
        assertEquals(clock.now - 1.hours, repo.running(account)!!.start)
    }

    @Test
    fun punchOutEndsRunningBreak() = runTest {
        repo.punchIn(account)
        clock.advance(1.hours)
        repo.startPause(account)
        clock.advance(10.minutes)
        repo.punchOut(account)
        val e = repo.observeRange(account, everything).first().single()
        assertTrue(e.pauses.isEmpty())
        assertEquals(clock.now - 10.minutes, e.end)
        assertEquals(1.hours, e.worked(clock.now))
    }

    @Test
    fun deleteIsSoftAndHidesEntry() = runTest {
        val id = repo.addEntry(account, clock.now - 2.hours, clock.now - 1.hours, "x")
        repo.deleteEntry(id)
        assertTrue(repo.observeRange(account, everything).first().isEmpty())
    }

    @Test
    fun updateRejectsEndBeforeStart() = runTest {
        val id = repo.addEntry(account, clock.now - 2.hours, clock.now - 1.hours, "")
        assertFailsWith<TimeTrackingException> { repo.updateEntry(id, clock.now - 1.hours, clock.now - 2.hours, "", WorkSelection.NONE) }
        repo.updateEntry(id, clock.now - 3.hours, clock.now - 1.hours, "fixed", WorkSelection.NONE)
        val e = repo.observeRange(account, everything).first().single()
        assertEquals(2.hours, e.worked(clock.now))
        assertEquals("fixed", e.note)
    }
}
