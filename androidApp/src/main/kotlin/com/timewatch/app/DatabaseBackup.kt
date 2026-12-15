package com.timewatch.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.timewatch.shared.data.LocalDatabase
import com.timewatch.shared.data.TimeTrackingException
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

    /** Validates [uri], keeps a safety copy of the current data, swaps the file in and restarts the app. */
    suspend fun importFrom(uri: Uri) = withContext(Dispatchers.IO) {
        val dbFile = local.file
        val incoming = File(dbFile.parentFile, "${dbFile.name}.importing")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw TimeTrackingException("Couldn't open that file.")
            input.use { src -> incoming.outputStream().use { src.copyTo(it) } }
            LocalDatabase.validateBackup(incoming)

            val backups = File(context.filesDir, "backups").apply { mkdirs() }
            val stamp = Clock.System.now().toString().replace(":", "-").substringBefore(".")
            File(backups, "before-import-$stamp.db").outputStream().use { local.snapshotTo(it) }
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

    private fun restart() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    fun suggestedFileName(): String = "timewatch-backup-${Clock.System.now().toString().substringBefore("T")}.db"
}
