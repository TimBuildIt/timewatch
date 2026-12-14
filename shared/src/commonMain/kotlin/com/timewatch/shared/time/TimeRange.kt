package com.timewatch.shared.time

import kotlinx.datetime.Instant
import kotlin.time.Duration

/** A half-open interval [start, end) in absolute (UTC) time. */
data class TimeRange(val start: Instant, val end: Instant) {
    init {
        require(end >= start) { "Range end ($end) is before start ($start)" }
    }

    val duration: Duration get() = end - start

    fun intersect(other: TimeRange): TimeRange? {
        val s = maxOf(start, other.start)
        val e = minOf(end, other.end)
        return if (e > s) TimeRange(s, e) else null
    }

    operator fun contains(instant: Instant): Boolean = instant >= start && instant < end
}
