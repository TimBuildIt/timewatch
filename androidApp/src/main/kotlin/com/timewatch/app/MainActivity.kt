package com.timewatch.app

import android.Manifest
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.timewatch.app.ui.runAction
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import android.text.format.DateFormat
import com.timewatch.app.ui.Fmt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.MainScreen
import com.timewatch.app.ui.theme.TimewatchTheme
import com.timewatch.app.ui.theme.isDarkTheme

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** The notification's Stop & edit: stop the timer, then ask Home to open the finished entry. */
    private fun handleIntent(intent: android.content.Intent?) {
        if (intent?.action != TimerNotifier.ACTION_STOP_EDIT) return
        intent.action = null
        val container = (application as TimewatchApp).container
        lifecycleScope.launch {
            container.runAction {
                val running = container.runningEntry() ?: return@runAction
                container.timeEntries.punchOut(running.accountId)
                container.editRequests.value = running.id
            }
        }
    }

    /** Leaving the app: switch the launcher icon if the Christmas theme started or ended. */
    override fun onStop() {
        super.onStop()
        val container = (application as TimewatchApp).container
        runCatching { LauncherIcon.update(this, container.settings.settings.value.holidayThemes) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TimewatchApp).container
        // Reopened by Android (from recent apps, or after turning the screen) it gets the intent it was first started
        // with again: an old Stop & edit must not stop a timer started since.
        val replayed = savedInstanceState != null || intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!replayed) handleIntent(intent)
        // The running-timer notification needs this on Android 13+. Asked once; the setting can turn it off.
        if (Build.VERSION.SDK_INT >= 33 && container.settings.settings.value.timerNotification &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            val dark = isDarkTheme(settings)
            val context = LocalContext.current
            Fmt.hour24 = when (settings.clock) {
                ClockFormat.System -> DateFormat.is24HourFormat(context)
                ClockFormat.H12 -> false
                ClockFormat.H24 -> true
            }
            // Status/navigation bar icons follow the app's theme, not just the phone's.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(
                        Color.argb(0xe6, 0xFF, 0xFF, 0xFF),
                        Color.argb(0x80, 0x1b, 0x1b, 0x1b),
                    ) { dark },
                )
                onDispose {}
            }
            TimewatchTheme(settings) {
                MainScreen(messages = container.messages)
                com.timewatch.app.ui.WhatsNewOnUpdate()
                com.timewatch.app.ui.UpdateCheckOnLaunch(settings.checkUpdates)
            }
        }
    }
}
