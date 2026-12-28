package com.timewatch.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.timewatch.shared.data.LocalDatabase
import com.timewatch.shared.data.TimeTrackingException
import com.timewatch.shared.importer.ImportSummary
import com.timewatch.shared.importer.TimetrackerReader
import com.timewatch.shared.model.WorkSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import java.io.File
import java.io.IOException

/**
 * Export the whole database to a file the user picks, or replace it with one.
 * Import never discards data silently: the current database is saved to
 * files/backups/before-import-<time>.db first.
 */
class DatabaseBackup(private val context: Context, private val container: AppContainer) {
    private val local: LocalDatabase get() = container.localDatabase

    suspend fun exportTo(uri: Uri) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri, "w")
            ?: throw IOException("Couldn't open the file to write.")
        out.use { local.snapshotTo(it) }
    }

    /**
     * Saves only the chosen companies: a copy of the database with every other company's records removed.
     * The file is an ordinary Timewatch backup.
     */
    suspend fun exportCompaniesTo(uri: Uri, accountIds: Collection<String>) = withContext(Dispatchers.IO) {
        require(accountIds.isNotEmpty())
        val copy = File(context.cacheDir, "company-export.db")
        try {
            copy.outputStream().use { local.snapshotTo(it) }
            android.database.sqlite.SQLiteDatabase.openDatabase(copy.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db ->
                val keep = accountIds.joinToString(",") { "?" }
                val args = accountIds.toTypedArray()
                db.execSQL("PRAGMA foreign_keys = OFF")
                db.beginTransaction()
                try {
                    db.execSQL("DELETE FROM time_pause WHERE entry_id NOT IN (SELECT id FROM time_entry WHERE account_id IN ($keep))", args)
                    for (table in COMPANY_TABLES) db.execSQL("DELETE FROM $table WHERE account_id NOT IN ($keep)", args)
                    db.execSQL("DELETE FROM server_account WHERE id NOT IN ($keep)", args)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                db.execSQL("VACUUM")
            }
            val out = context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("Couldn't open the file to write.")
            out.use { o -> copy.inputStream().use { it.copyTo(o) } }
        } finally {
            listOf("", "-wal", "-shm", "-journal").forEach { File(copy.path + it).delete() }
        }
    }

    /** One file per company, created in the folder [tree] the user picked. */
    suspend fun exportCompaniesSeparately(tree: Uri, accountIds: Collection<String>) {
        val folder = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        for (id in accountIds) {
            val name = suggestedFileName(container.companyName(id))
            val file = withContext(Dispatchers.IO) {
                android.provider.DocumentsContract.createDocument(context.contentResolver, folder, "application/octet-stream", name)
            } ?: throw IOException("Couldn't create $name in that folder.")
            exportCompaniesTo(file, listOf(id))
        }
    }

    /** What kind of backup [uri] is, so one Import button can handle each. */
    suspend fun detect(uri: Uri): ImportKind = withContext(Dispatchers.IO) {
        val probe = File(context.cacheDir, "import-probe.db")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw TimeTrackingException("Couldn't open that file.")
            input.use { src -> probe.outputStream().use { src.copyTo(it) } }
            when {
                TimetrackerReader.isTimetrackerBackup(probe) -> ImportKind.Timetracker
                runCatching { LocalDatabase.validateBackup(probe) }.isSuccess -> ImportKind.Timewatch
                else -> throw TimeTrackingException("That file isn't a backup Timewatch can import. See the list of supported apps.")
            }
        } finally {
            listOf("", "-wal", "-shm", "-journal").forEach { File(probe.path + it).delete() }
        }
    }

    /** Validates [uri], keeps a safety copy of the current data, swaps the file in and restarts the app. */
    suspend fun importFrom(uri: Uri) = replaceWith("before-import") {
        context.contentResolver.openInputStream(uri) ?: throw TimeTrackingException("Couldn't open that file.")
    }

    /** The copies kept before each import, restore and wipe, newest first. */
    suspend fun safetyCopies(): List<SafetyCopy> = withContext(Dispatchers.IO) {
        backupsDir().listFiles().orEmpty().filter { it.name.endsWith(".db") }.sortedByDescending { it.lastModified() }
            .map { SafetyCopy(it, kotlinx.datetime.Instant.fromEpochMilliseconds(it.lastModified()), it.length()) }
    }

    /** Replaces the current data with [copy] (keeping a copy of the current data first) and restarts the app. */
    suspend fun restore(copy: SafetyCopy) = replaceWith("before-restore") { copy.file.inputStream() }

    suspend fun deleteCopy(copy: SafetyCopy) = withContext(Dispatchers.IO) {
        if (!copy.file.delete() && copy.file.exists()) throw IOException("Couldn't delete that copy.")
    }

    private suspend fun replaceWith(copyName: String, open: () -> java.io.InputStream) = withContext(Dispatchers.IO) {
        val dbFile = local.file
        val incoming = File(dbFile.parentFile, "${dbFile.name}.importing")
        try {
            open().use { src -> incoming.outputStream().use { src.copyTo(it) } }
            if (TimetrackerReader.isTimetrackerBackup(incoming)) {
                throw TimeTrackingException("That is a Time Tracker backup. Use \"Import from Time Tracker\" instead.")
            }
            LocalDatabase.validateBackup(incoming)

            safetyCopy(copyName)
        } catch (e: Exception) {
            incoming.delete()
            throw e
        }

        // Point of no return: the old file is safe in backups/, the new one is validated on the same disk.
        local.close()
        listOf("-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
        if (!incoming.renameTo(dbFile)) {
            incoming.copyTo(dbFile, overwrite = true)
            incoming.delete()
        }
        restart()
    }

    /**
     * Adds the records of a "Time Tracker" app backup to the current data (nothing is replaced). The current
     * data is saved to files/backups first. Importing the same file again adds nothing.
     */
    suspend fun importTimetracker(uri: Uri): ImportSummary = withContext(Dispatchers.IO) {
        val incoming = File(context.cacheDir, "timetracker-import.db")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw TimeTrackingException("Couldn't open that file.")
            input.use { src -> incoming.outputStream().use { src.copyTo(it) } }
            if (!TimetrackerReader.isTimetrackerBackup(incoming)) throw TimeTrackingException("That isn't a Time Tracker backup.")
            val data = TimetrackerReader.read(incoming)
            safetyCopy("before-timetracker-import")
            container.timetrackerImporter.import(container.accountId, data, container.periods.timeZone)
        } finally {
            incoming.delete()
        }
    }

    /** Erases every record after saving a copy to files/backups. Settings stay. The app restarts so no screen holds on to erased items. */
    suspend fun wipe() = withContext(Dispatchers.IO) {
        safetyCopy("before-wipe")
        local.wipe()
        container.settings.saveWork(container.accountId, WorkSelection.NONE, sync = true)
        restart()
    }

    private fun safetyCopy(prefix: String) {
        val stamp = Clock.System.now().toString().replace(":", "-").substringBefore(".")
        val file = File(backupsDir(), "$prefix-$stamp.db")
        try {
            file.outputStream().use { local.snapshotTo(it) }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        // Only once the new one is safely written: the newest ones stay, the oldest go.
        backupsDir().listFiles().orEmpty().filter { it.name.endsWith(".db") }.sortedByDescending { it.lastModified() }.drop(MAX_COPIES).forEach { it.delete() }
    }

    private fun backupsDir() = File(context.filesDir, "backups").apply { mkdirs() }

    private fun restart() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    fun suggestedFileName(company: String? = null): String =
        "timewatch-" + (company?.let { it.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').lowercase().ifEmpty { "company" } + "-" } ?: "backup-") +
            "${Clock.System.now().toString().substringBefore("T")}.db"
}

/** How many safety copies are kept. */
const val MAX_COPIES = 10

/** A copy of the whole database, kept inside the app before something replaced or erased it. */
data class SafetyCopy(val file: File, val savedAt: kotlinx.datetime.Instant, val bytes: Long) {
    val reason: String get() = when {
        file.name.startsWith("before-wipe") -> "Before wiping the database"
        file.name.startsWith("before-restore") -> "Before restoring a copy"
        file.name.startsWith("before-timetracker") -> "Before a Time Tracker import"
        else -> "Before importing a backup"
    }
}

/** Tables whose rows belong to one company (by account_id). */
private val COMPANY_TABLES = listOf("time_entry", "invoice_item", "invoice_payment", "invoice", "task", "project", "client", "rate", "mileage_rate", "tax_rate", "invoice_template")

/** The backups the Import button understands. */
enum class ImportKind(val app: String, val file: String, val effect: String) {
    Timewatch("Timewatch", "timewatch-….db (Export on this page)", "Replaces everything on this phone (your current data is saved first)."),
    Timetracker("Time Tracker", "timetracker_….db (its Backup)", "Adds its clients, projects, entries and invoices to the active company. Importing twice adds nothing."),
}
