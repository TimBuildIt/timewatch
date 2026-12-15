package com.timewatch.shared.importer

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.timewatch.shared.data.TimeTrackingException
import kotlinx.datetime.LocalDate
import java.io.File

/** Reads a "Time Tracker" app backup (an SQLite file with TIMES, CLIENT, PROJECT and INVOICE tables). */
object TimetrackerReader {
    fun isTimetrackerBackup(file: File): Boolean = runCatching {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { tables(it).containsAll(listOf("TIMES", "CLIENT", "PROJECT")) }
    }.getOrDefault(false)

    fun read(file: File): TimetrackerBackup {
        val db = try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        } catch (e: Exception) {
            throw TimeTrackingException("That file can't be opened: ${e.message}")
        }
        return db.use {
            val tables = tables(it)
            if (!tables.containsAll(listOf("TIMES", "CLIENT", "PROJECT"))) throw TimeTrackingException("That isn't a Time Tracker backup.")
            val clients = it.rows("SELECT rowid, client FROM CLIENT") { c -> TimetrackerBackup.Client(c.getLong(0), c.str(1)) }
            val projects = it.rows("SELECT rowid, clientId, name, price FROM PROJECT") { c ->
                TimetrackerBackup.Project(c.getLong(0), c.longOrNull(1), c.str(2), c.doubleOr(3))
            }
            val times = it.rows(
                "SELECT rowid, clientId, clientName, project, projectName, notes, remark, date1, date2, breaks, amountPerhour, amount, status FROM TIMES",
            ) { c ->
                val start = TimetrackerImporter.parseTime(c.str(7)) ?: return@rows null
                TimetrackerBackup.Time(
                    key = c.getLong(0),
                    clientKey = c.longOrNull(1),
                    clientName = c.str(2),
                    projectKey = c.longOrNull(3),
                    projectName = c.str(4),
                    note = listOf(c.str(5), c.str(6)).filter { s -> s.isNotBlank() }.joinToString("\n"),
                    start = start,
                    end = c.str(8).takeIf { s -> s.isNotBlank() }?.let(TimetrackerImporter::parseTime),
                    breakMinutes = c.longOrNull(9)?.toInt() ?: 0,
                    hourly = c.doubleOr(10),
                    amount = c.doubleOr(11),
                    status = c.longOrNull(12)?.toInt() ?: 0,
                )
            }.filterNotNull()
            val links = if ("INVOICE_TIME" in tables) {
                it.rows("SELECT invoiceId, timeId FROM INVOICE_TIME") { c -> c.getLong(0) to c.getLong(1) }.groupBy({ p -> p.first }, { p -> p.second })
            } else emptyMap()
            val invoices = if ("INVOICE" in tables) {
                it.rows("SELECT invoiceId, invoiceNum, clientId, clientName, createDate, totalMinute, total, paid FROM INVOICE WHERE archive IS NULL OR archive = 0") { c ->
                    TimetrackerBackup.Invoice(
                        key = c.getLong(0),
                        number = c.str(1),
                        clientKey = c.longOrNull(2),
                        clientName = c.str(3),
                        created = c.str(4).takeIf { s -> s.isNotBlank() }?.let { s -> runCatching { LocalDate.parse(s.take(10)) }.getOrNull() },
                        totalMinutes = c.longOrNull(5) ?: 0,
                        total = c.doubleOr(6),
                        paid = c.doubleOr(7),
                        timeKeys = links[c.getLong(0)].orEmpty(),
                    )
                }
            } else emptyList()
            TimetrackerBackup(clients, projects, times, invoices)
        }
    }

    private fun tables(db: SQLiteDatabase): Set<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun <T> SQLiteDatabase.rows(sql: String, map: (Cursor) -> T): List<T> =
        rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }

    private fun Cursor.str(i: Int): String = if (isNull(i)) "" else getString(i)
    private fun Cursor.longOrNull(i: Int): Long? = if (isNull(i)) null else getLong(i)
    private fun Cursor.doubleOr(i: Int): Double = if (isNull(i)) 0.0 else getDouble(i)
}
