package com.timewatch.shared.importer

import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.db.TimewatchDatabase
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.math.roundToLong
import kotlin.uuid.Uuid

/**
 * Data read from a backup of the "Time Tracker" Android app (timetracker_*.db). Keys are that app's
 * row ids; times are local wall-clock times as that app stores them.
 */
data class TimetrackerBackup(
    val clients: List<Client>,
    val projects: List<Project>,
    val times: List<Time>,
    val invoices: List<Invoice>,
) {
    data class Client(val key: Long, val name: String)
    data class Project(val key: Long, val clientKey: Long?, val name: String, val hourly: Double)
    data class Time(
        val key: Long,
        val clientKey: Long?,
        val clientName: String,
        val projectKey: Long?,
        val projectName: String,
        val note: String,
        val start: LocalDateTime,
        val end: LocalDateTime?,
        val breakMinutes: Int,
        val hourly: Double,
        val amount: Double,
        /** 0 open, 3 paid; anything else is treated as invoiced. */
        val status: Int,
    )
    data class Invoice(
        val key: Long,
        val number: String,
        val clientKey: Long?,
        val clientName: String,
        val created: LocalDate?,
        val totalMinutes: Long,
        val total: Double,
        val paid: Double,
        val timeKeys: List<Long>,
    )
}

data class ImportSummary(
    val clientsAdded: Int,
    val projectsAdded: Int,
    val ratesAdded: Int,
    val entriesAdded: Int,
    val entriesSkipped: Int,
    val invoicesAdded: Int,
) {
    fun describe(): String = buildString {
        append("Imported $entriesAdded ${if (entriesAdded == 1) "entry" else "entries"}")
        if (invoicesAdded > 0) append(", $invoicesAdded invoice${if (invoicesAdded == 1) "" else "s"}")
        if (clientsAdded > 0) append(", $clientsAdded client${if (clientsAdded == 1) "" else "s"}")
        if (projectsAdded > 0) append(", $projectsAdded project${if (projectsAdded == 1) "" else "s"}")
        if (entriesSkipped > 0) append(". $entriesSkipped already imported before were skipped")
        append(".")
    }
}

/**
 * Adds a [TimetrackerBackup] to an account, all in one transaction. Nothing existing is changed:
 * clients and projects are matched by name, rates by amount, and entries/invoices imported before
 * (recognized by their import key) are skipped, so importing the same file twice adds nothing.
 */
class TimetrackerImporter(
    private val db: TimewatchDatabase,
    private val clock: Clock = Clock.System,
    private val newId: () -> String = { Uuid.random().toString() },
) {
    fun import(accountId: String, backup: TimetrackerBackup, timeZone: TimeZone): ImportSummary {
        val now = clock.now().toEpochMilliseconds()
        var clientsAdded = 0
        var projectsAdded = 0
        var ratesAdded = 0
        var entriesAdded = 0
        var entriesSkipped = 0
        var invoicesAdded = 0

        return db.transactionWithResult {
            // ---- Clients, by name
            val clientIds = db.clientQueries.selectAll(accountId).executeAsList()
                .filter { it.deleted_at == null }.associate { it.name.lowercase() to it.id }.toMutableMap()
            fun clientId(name: String): String? {
                val clean = name.trim().ifEmpty { return null }
                return clientIds.getOrPut(clean.lowercase()) {
                    newId().also { db.clientQueries.insert(it, accountId, clean, null, now, now); clientsAdded++ }
                }
            }
            val clientByKey = backup.clients.associate { it.key to it.name }

            // ---- Rates, by amount
            val rateIds = db.rateQueries.selectAll(accountId).executeAsList()
                .filter { it.deleted_at == null && it.client_id == null && it.project_id == null && it.task_id == null }.groupBy { it.hourly_cents }.mapValues { it.value.first().id }.toMutableMap()
            fun rateId(hourly: Double): String? {
                val cents = (hourly * 100).roundToLong().takeIf { it > 0 } ?: return null
                return rateIds.getOrPut(cents) {
                    newId().also { db.rateQueries.insert(it, accountId, "", cents, null, null, 150, now, now); ratesAdded++ }
                }
            }

            // ---- Projects, by client and name
            val projects = db.projectQueries.selectAll(accountId).executeAsList().filter { it.deleted_at == null }
            val projectIds = projects.associate { (it.client_id to it.name.lowercase()) to it.id }.toMutableMap()
            val projectHourly = backup.projects.associate { it.key to it.hourly }
            fun projectId(clientId: String?, name: String, hourly: Double?): String? {
                val clean = name.trim().ifEmpty { return null }
                return projectIds.getOrPut(clientId to clean.lowercase()) {
                    newId().also {
                        val rate = hourly?.let(::rateId)
                        db.projectQueries.insert(it, accountId, clientId, clean, rate, now, now)
                        if (rate != null) db.projectQueries.setRate("List", rate, rate, now, it)
                        projectsAdded++
                    }
                }
            }
            backup.projects.forEach { p -> projectId(p.clientKey?.let(clientByKey::get)?.let(::clientId), p.name, p.hourly) }

            // ---- Invoices first, so entries can point at them
            val invoiceOf = HashMap<Long, Pair<String, Boolean>>()
            backup.invoices.forEach { inv ->
                val key = "timetracker:invoice:${inv.number}:${inv.created}"
                val paid = inv.total > 0 && inv.paid + 0.005 >= inv.total || inv.total == 0.0 && inv.paid > 0
                val existing = db.invoiceQueries.selectByImportKey(accountId, key).executeAsOneOrNull()
                val id = existing ?: newId().also {
                    val times = backup.times.filter { t -> t.key in inv.timeKeys }
                    db.invoiceQueries.insert(
                        it, accountId,
                        clientId(inv.clientName.ifBlank { inv.clientKey?.let(clientByKey::get).orEmpty() }),
                        inv.number.ifBlank { "Imported ${inv.key}" },
                        (inv.created ?: times.minOfOrNull { t -> t.start.date } ?: LocalDate(1970, 1, 1)).toString(),
                        times.minOfOrNull { t -> t.start.date }?.toString(),
                        times.maxOfOrNull { t -> t.start.date }?.toString(),
                        inv.totalMinutes,
                        (inv.total * 100).roundToLong(),
                        if (paid) "paid" else "invoiced",
                        1, 1, "", key, now, now,
                    )
                    val paidCents = (inv.paid * 100).roundToLong()
                    if (paidCents > 0 || paid) {
                        // What was paid, as one payment on the invoice date.
                        db.invoicePaymentQueries.insert(
                            newId(), accountId, it, (inv.created ?: times.minOfOrNull { t -> t.start.date } ?: LocalDate(1970, 1, 1)).toString(),
                            paidCents, "", "", now, now,
                        )
                    }
                    invoicesAdded++
                }
                inv.timeKeys.forEach { invoiceOf[it] = id to paid }
            }

            // ---- Entries
            backup.times.forEach { t ->
                val key = "timetracker:time:${t.key}:${t.start}"
                if (db.timeEntryQueries.selectByImportKey(accountId, key).executeAsOneOrNull() != null) {
                    entriesSkipped++
                    return@forEach
                }
                val start = t.start.toInstant(timeZone)
                val end = t.end?.toInstant(timeZone)
                if (end != null && end < start) throw TimeTrackingException("An entry in the file ends before it starts (${t.start}).")
                val client = clientId(t.clientName.ifBlank { t.clientKey?.let(clientByKey::get).orEmpty() })
                val project = projectId(client, t.projectName, t.projectKey?.let(projectHourly::get))
                val cents = (t.hourly * 100).roundToLong().takeIf { it > 0 }
                val invoice = invoiceOf[t.key]
                val status = when {
                    invoice?.second == true || t.status == 3 -> "paid"
                    invoice != null || t.status != 0 -> "invoiced"
                    else -> "unbilled"
                }
                val spanMinutes = if (end == null) Long.MAX_VALUE else (end - start).inWholeMinutes
                db.timeEntryQueries.insertImported(
                    newId(), accountId, start.toEpochMilliseconds(), end?.toEpochMilliseconds(), t.note.trim(), now, now,
                    client, project, null, cents?.let { rateId(t.hourly) }, cents,
                    null, null, if (cents != null) 150 else null,
                    t.breakMinutes.toLong().coerceIn(0, spanMinutes),
                    status, invoice?.first,
                    if (status == "paid") (t.amount * 100).roundToLong().takeIf { cents != null } else null,
                    key,
                )
                entriesAdded++
            }
            ImportSummary(clientsAdded, projectsAdded, ratesAdded, entriesAdded, entriesSkipped, invoicesAdded)
        }
    }

    companion object {
        /** "2026-12-10 07:06" → local date-time. */
        fun parseTime(text: String): LocalDateTime? = runCatching {
            val t = text.trim()
            val (d, time) = t.split(' ', limit = 2).let { it[0] to it.getOrElse(1) { "00:00" } }
            val (h, m) = time.split(':').let { it[0].toInt() to it.getOrElse(1) { "0" }.take(2).toInt() }
            LocalDateTime(LocalDate.parse(d), kotlinx.datetime.LocalTime(h, m))
        }.getOrNull()
    }
}
