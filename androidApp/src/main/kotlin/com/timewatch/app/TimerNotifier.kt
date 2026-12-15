package com.timewatch.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import android.util.Log
import androidx.core.content.ContextCompat
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.time.formatHm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * A notification that stays while the timer runs: client · project · task, the time worked (counted
 * by the system, so the app doesn't wake up every second), when it started, the break so far, and
 * Pause/Resume, Stop and Stop & edit buttons. It only changes when the running entry changes.
 */
class TimerNotifier(private val context: Context, private val container: AppContainer) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start() {
        createChannel()
        scope.launch {
            combine(
                container.timeEntries.observeRunning(container.accountId),
                container.catalog.observe(container.accountId),
                container.settings.settings.map { it.timerNotification }.distinctUntilChanged(),
            ) { running, catalog, enabled -> Triple(running, catalog, enabled) }
                .collect { (running, catalog, enabled) ->
                    if (running == null || !enabled) manager.cancel(NOTIFICATION_ID)
                    else show(running, catalog)
                }
        }
    }

    private fun show(entry: TimeEntry, catalog: com.timewatch.shared.model.Catalog) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val now = Clock.System.now()
        val tz = TimeZone.currentSystemDefault()
        val breakSoFar = entry.pauses.fold(Duration.ZERO) { t, p -> t + ((p.end ?: now) - p.start) } + entry.breakMinutes.minutes
        val worked = (now - entry.start) - breakSoFar
        val work = listOfNotNull(
            catalog.client(entry.work.clientId)?.name,
            catalog.project(entry.work.projectId)?.name,
            catalog.task(entry.work.taskId)?.name,
        ).joinToString(" · ").ifEmpty { "No client" }
        val started = Fmt.time(entry.start.toLocalDateTime(tz).time)
        val details = buildString {
            append("Started $started")
            if (breakSoFar > Duration.ZERO || entry.isPaused) append(" · Break ${breakSoFar.formatHm()}")
            if (entry.isPaused) append(" · Paused, ${worked.formatHm()} worked")
        }

        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Custom layout so the three buttons sit on the right as icons.
        val workedMs = worked.inWholeMilliseconds.coerceAtLeast(0)
        val views = RemoteViews(context.packageName, R.layout.notification_timer).apply {
            setTextViewText(R.id.title, work)
            setTextViewText(R.id.details, details)
            // The system counts up from here, so the app isn't woken every second; frozen while on a break.
            setChronometer(R.id.worked, SystemClock.elapsedRealtime() - workedMs, null, !entry.isPaused)
            setImageViewResource(R.id.pause, if (entry.isPaused) R.drawable.ic_notif_play else R.drawable.ic_notif_pause)
            setContentDescription(R.id.pause, if (entry.isPaused) "Resume" else "Pause")
            setOnClickPendingIntent(R.id.pause, broadcast(ACTION_PAUSE, 1))
            setOnClickPendingIntent(R.id.stop, broadcast(ACTION_STOP, 2))
            setOnClickPendingIntent(R.id.stop_edit, stopAndEdit())
        }
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(work)
            .setContentText(details)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(views)
            .setCustomBigContentView(views)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun broadcast(action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        context, code,
        Intent(context, TimerActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Opens the app, which stops the timer and opens the entry for a note and other changes. */
    private fun stopAndEdit(): PendingIntent = PendingIntent.getActivity(
        context, 3,
        Intent(context, MainActivity::class.java).setAction(ACTION_STOP_EDIT).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Running timer", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows the running timer with Pause and Stop buttons"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "timer"
        const val NOTIFICATION_ID = 1
        const val ACTION_PAUSE = "com.timewatch.app.action.PAUSE"
        const val ACTION_STOP = "com.timewatch.app.action.STOP"
        const val ACTION_STOP_EDIT = "com.timewatch.app.action.STOP_EDIT"
    }
}

/** Handles the notification's Pause/Resume and Stop buttons. */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as TimewatchApp).container
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = container.timeEntries
                val running = repo.running(container.accountId)
                when {
                    running == null -> Unit
                    intent.action == TimerNotifier.ACTION_STOP -> repo.punchOut(container.accountId)
                    intent.action == TimerNotifier.ACTION_PAUSE ->
                        if (running.isPaused) repo.endPause(container.accountId) else repo.startPause(container.accountId)
                }
            } catch (e: Exception) {
                Log.e("Timewatch", "Timer action failed", e)
                container.showMessage("Couldn't update the timer: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
