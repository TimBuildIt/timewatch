package com.timewatch.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One version's notes from assets/release_notes.md ("## 0.9.0" then "- " lines). */
data class ReleaseNotes(val version: String, val items: List<String>)

object WhatsNew {
    private const val PREFS = "whats_new"
    private const val KEY = "lastSeenVersion"

    fun currentVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""

    fun all(context: Context): List<ReleaseNotes> = runCatching {
        val text = context.assets.open("release_notes.md").bufferedReader().use { it.readText() }
        text.split(Regex("(?m)^## ")).filter { it.isNotBlank() }.map { block ->
            val lines = block.lines()
            ReleaseNotes(lines.first().trim(), lines.drop(1).filter { it.startsWith("- ") }.map { it.removePrefix("- ").trim() })
        }
    }.getOrDefault(emptyList())

    /**
     * Notes to show once after an update, or null. A fresh install shows nothing: it only remembers the version.
     * Updates from before this screen existed (no version remembered) are told apart from new installs by the
     * package's install and update times.
     */
    fun pending(context: Context): ReleaseNotes? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = currentVersion(context)
        val seen = prefs.getString(KEY, null)
        if (seen == current) return null
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val updated = seen != null || info.lastUpdateTime > info.firstInstallTime
        if (!updated) {
            markSeen(context)
            return null
        }
        return all(context).firstOrNull { it.version == current }
    }

    fun markSeen(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, currentVersion(context)).apply()
    }
}

/** Shows this version's notes once after an update. */
@Composable
fun WhatsNewOnUpdate() {
    val context = LocalContext.current
    var notes by remember { mutableStateOf(WhatsNew.pending(context)) }
    notes?.let {
        ReleaseNotesDialog(it) {
            WhatsNew.markSeen(context)
            notes = null
        }
    }
}

@Composable
fun ReleaseNotesDialog(notes: ReleaseNotes, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("What's new in ${notes.version}") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                notes.items.forEach { item ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Text("•", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(16.dp))
                        Text(item, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onClose, shape = MaterialTheme.shapes.small) { Text("Got it") } },
    )
}
