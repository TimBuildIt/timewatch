package com.timewatch.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/** A calendar on the phone (Google, Samsung, Outlook, …), as the phone's shared calendar store lists it. */
data class PhoneCalendarInfo(val id: Long, val name: String, val account: String, val color: Int)

/** One occurrence of an event (a repeating event gives one per time it happens). */
data class PhoneEvent(
    val id: Long,
    val calendarId: Long,
    val title: String,
    val begin: Instant,
    val end: Instant,
    val allDay: Boolean,
    val color: Int,
    val location: String?,
) {
    /** Tells one occurrence from another (a repeating event shares its id). */
    val key: String get() = "$id-${begin.toEpochMilliseconds()}"

    /** The local days it covers (an all-day event's dates are stored in UTC; its end is exclusive). */
    fun days(zone: TimeZone): List<LocalDate> {
        val tz = if (allDay) TimeZone.UTC else zone
        val first = begin.toLocalDateTime(tz).date
        val last = if (allDay) end.toLocalDateTime(tz).date.minus(1, DateTimeUnit.DAY)
        else Instant.fromEpochMilliseconds(maxOf(begin.toEpochMilliseconds(), end.toEpochMilliseconds() - 1)).toLocalDateTime(tz).date
        return generateSequence(first) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= maxOf(first, last) }.take(366).toList()
    }
}

/**
 * Reads the phone's calendars and events, read-only. Nothing is saved in Timewatch or sent anywhere: the events
 * are only shown on the calendar. Everything here needs the calendar permission; without it the lists are empty.
 */
object PhoneCalendar {
    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun calendars(context: Context): List<PhoneCalendarInfo> = withContext(Dispatchers.IO) {
        if (!allowed(context)) return@withContext emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
        )
        runCatching {
            context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, projection, "${CalendarContract.Calendars.VISIBLE} = 1", null, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(PhoneCalendarInfo(c.getLong(0), c.getString(1) ?: "Calendar", c.getString(2) ?: "", c.getInt(3)))
                    }
                }
            }
        }.getOrNull().orEmpty().sortedWith(compareBy({ it.account.lowercase() }, { it.name.lowercase() }))
    }

    /** Events from [from] up to [toExclusive] (local days) in the given calendars. */
    suspend fun events(context: Context, from: LocalDate, toExclusive: LocalDate, zone: TimeZone, calendarIds: Set<Long>): List<PhoneEvent> =
        withContext(Dispatchers.IO) {
            if (calendarIds.isEmpty() || !allowed(context)) return@withContext emptyList()
            // A day either side, so all-day events (stored in UTC) are caught whatever the time zone.
            val begin = from.minus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
            val end = toExclusive.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone).toEpochMilliseconds()
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                ContentUris.appendId(it, begin)
                ContentUris.appendId(it, end)
            }.build()
            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.CALENDAR_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.DISPLAY_COLOR,
                CalendarContract.Instances.EVENT_LOCATION,
            )
            val ids = calendarIds.joinToString(",")
            runCatching {
                context.contentResolver.query(uri, projection, "${CalendarContract.Instances.CALENDAR_ID} IN ($ids)", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            add(
                                PhoneEvent(
                                    id = c.getLong(0),
                                    calendarId = c.getLong(1),
                                    title = c.getString(2)?.takeIf { it.isNotBlank() } ?: "(No title)",
                                    begin = Instant.fromEpochMilliseconds(c.getLong(3)),
                                    end = Instant.fromEpochMilliseconds(c.getLong(4)),
                                    allDay = c.getInt(5) == 1,
                                    color = c.getInt(6),
                                    location = c.getString(7)?.takeIf { it.isNotBlank() },
                                ),
                            )
                        }
                    }
                }
            }.getOrNull().orEmpty()
        }

    /** Emits whenever the phone's calendar changes (an event added or synced), so the calendar can reload. */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        if (allowed(context)) {
            runCatching { context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer) }
        }
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }
}
