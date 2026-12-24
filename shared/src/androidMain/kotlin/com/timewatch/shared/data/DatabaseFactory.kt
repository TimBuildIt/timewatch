package com.timewatch.shared.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.timewatch.shared.db.TimewatchDatabase
import java.io.File
import java.io.OutputStream

/**
 * The app's SQLite database file: opens it (creating or migrating as needed, with foreign keys
 * enforced) and supports whole-file backup and restore.
 */
class LocalDatabase(private val context: Context, val name: String = "timewatch.db") {
    private val driver = AndroidSqliteDriver(
        schema = TimewatchDatabase.Schema,
        context = context,
        name = name,
        callback = object : AndroidSqliteDriver.Callback(TimewatchDatabase.Schema) {
            override fun onOpen(db: SupportSQLiteDatabase) {
                db.setForeignKeyConstraintsEnabled(true)
            }
        },
    )
    val db = TimewatchDatabase(driver)
    val file: File get() = context.getDatabasePath(name)

    /**
     * Writes a consistent copy of the database to [out]. Pending WAL changes are merged into the
     * main file first, and a write transaction is held while copying so nothing changes mid-copy.
     */
    fun snapshotTo(out: OutputStream) {
        driver.executeQuery(null, "PRAGMA wal_checkpoint(TRUNCATE)", { cursor ->
            cursor.next()
            QueryResult.Value(Unit)
        }, 0)
        db.transaction { file.inputStream().use { it.copyTo(out) } }
    }

    /** Erases every record (accounts stay). Take a backup first. */
    fun wipe() = db.wipeQueries.wipeAll()

    /** After this the database can't be used; the app must restart. */
    fun close() = driver.close()

    companion object {
        /**
         * Checks that [candidate] is a Timewatch database this app version can open (same or older
         * schema). Throws [TimeTrackingException] with a user-facing reason otherwise.
         */
        fun validateBackup(candidate: File) {
            val header = candidate.inputStream().use { input -> ByteArray(16).also { input.read(it) } }
            if (!header.decodeToString().startsWith("SQLite format 3")) {
                throw TimeTrackingException("That file isn't a Timewatch backup.")
            }
            val db = try {
                SQLiteDatabase.openDatabase(candidate.path, null, SQLiteDatabase.OPEN_READONLY)
            } catch (e: Exception) {
                throw TimeTrackingException("That backup can't be opened: ${e.message}")
            }
            db.use {
                val version = it.version
                val tables = it.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(0)) }
                }
                if (!tables.containsAll(listOf("server_account", "time_entry", "time_pause"))) {
                    throw TimeTrackingException("That file isn't a Timewatch backup.")
                }
                if (version > TimewatchDatabase.Schema.version) {
                    throw TimeTrackingException("That backup is from a newer version of Timewatch. Update the app first.")
                }
                val intact = it.rawQuery("PRAGMA quick_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
                if (!intact) throw TimeTrackingException("That backup is damaged, so it wasn't used.")
                if (version < 1) throw TimeTrackingException("That backup has no version information.")
            }
        }
    }
}
