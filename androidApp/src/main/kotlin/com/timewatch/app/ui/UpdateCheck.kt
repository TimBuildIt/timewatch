package com.timewatch.app.ui

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/** A release on GitHub. [apkUrl] is the APK to download, when the release has one. */
data class AppRelease(val version: String, val notes: String, val pageUrl: String, val apkUrl: String?)

/**
 * Looks for a newer release on GitHub. Only the request itself goes out: nothing about the user or their data.
 * The automatic check runs when the app opens, at most once a day, and never retries in the background.
 */
object UpdateCheck {
    private const val LATEST = "https://api.github.com/repos/TimBuildIt/timewatch/releases/latest"
    private const val PREFS = "updates"
    private const val LAST_DAY = "lastCheckDay"

    fun dueToday(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_DAY, -1) != LocalDate.now().toEpochDay()

    fun markChecked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(LAST_DAY, LocalDate.now().toEpochDay()).apply()
    }

    /** The latest release. Throws [IOException] when GitHub can't be reached. */
    suspend fun latest(): AppRelease = withContext(Dispatchers.IO) {
        val connection = URL(LATEST).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Timewatch-Android")
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val assets = json.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }?.optString("browser_download_url")
            AppRelease(
                version = json.optString("tag_name").removePrefix("v"),
                notes = json.optString("body"),
                pageUrl = json.optString("html_url"),
                apkUrl = apk,
            )
        } catch (e: org.json.JSONException) {
            throw IOException("Unexpected answer from GitHub", e)
        } catch (e: SecurityException) {
            // No INTERNET permission (or it was taken away).
            throw IOException("Network not allowed", e)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * What to tell the user when a check fails. Android (and some phones' own network switches) can keep an app
     * off the network; that looks like being offline, so when the phone itself is online, say so.
     */
    fun failureMessage(context: Context, e: IOException): String {
        val chain = generateSequence<Throwable>(e) { it.cause }.toList()
        val denied = chain.any { it is SecurityException || it.message?.contains("EACCES") == true || it.message?.contains("Permission denied") == true }
        val online = phoneOnline(context)
        return when {
            denied || (online && chain.any { it is java.net.UnknownHostException }) ->
                "Timewatch isn't allowed to use the network. Allow it in Android's app settings (Network or Mobile data & Wi-Fi)."
            !online -> "No internet connection. If you are online, check that Timewatch is allowed to use the network in Android's app settings."
            else -> "Couldn't reach GitHub. Try again later."
        }
    }

    /** True when Android says the phone has a working internet connection. */
    private fun phoneOnline(context: Context): Boolean = try {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    } catch (e: SecurityException) {
        false
    }

    /** Opens Android's settings page for this app, where its network access can be turned on. */
    fun openAppSettings(context: Context) {
        context.startActivity(
            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * True when [remote] ("0.11.0") is a later version than [current]. A release candidate comes before its
     * release: 1.0.0-rc1 < 1.0.0-rc2 < 1.0.0.
     */
    fun isNewer(remote: String, current: String): Boolean {
        fun main(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        fun pre(v: String) = v.trim().substringAfter('-', "").takeIf { it.isNotEmpty() }
            ?.let { s -> Regex("\\d+").findAll(s).map { it.value.toInt() }.toList() }
        val a = main(remote)
        val b = main(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        val pa = pre(remote)
        val pb = pre(current)
        return when {
            pa == null -> pb != null
            pb == null -> false
            else -> (pa.firstOrNull() ?: 0) > (pb.firstOrNull() ?: 0)
        }
    }
}

/** When the app opens: checks for an update once a day (if turned on) and offers it. */
@Composable
fun UpdateCheckOnLaunch(enabled: Boolean) {
    val context = LocalContext.current
    var found by remember { mutableStateOf<AppRelease?>(null) }
    LaunchedEffect(enabled) {
        if (!enabled || !UpdateCheck.dueToday(context)) return@LaunchedEffect
        try {
            val release = UpdateCheck.latest()
            UpdateCheck.markChecked(context)
            if (UpdateCheck.isNewer(release.version, WhatsNew.currentVersion(context))) found = release
        } catch (e: IOException) {
            // Offline or GitHub unreachable: try again the next time the app opens.
            Log.i("Timewatch", "Update check failed: ${e.message}")
        }
    }
    found?.let { UpdateDialog(it) { found = null } }
}

@Composable
fun UpdateDialog(release: AppRelease, onClose: () -> Unit) {
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Timewatch ${release.version} is available") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text(
                    release.notes.lines().filter { it.isNotBlank() && !it.startsWith("#") }.joinToString("\n") { it.replace(Regex("^[-*] "), "• ") }
                        .ifBlank { "A newer version is ready to download." },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onClose(); uri.openUri(release.apkUrl ?: release.pageUrl) }, shape = MaterialTheme.shapes.small) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Later") } },
    )
}
