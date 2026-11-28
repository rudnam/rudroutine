package com.rudnam.routine.core.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Who is signed in, as the server says (GET /api/me). */
data class Me(val email: String, val hasPassword: Boolean, val demo: Boolean, val confirmEmail: Boolean)

/** The ways the server offers to sign in. */
data class AuthOptions(val google: Boolean, val demo: Boolean, val reset: Boolean)

data class Item(val id: Long, val name: String)

/**
 * A routine: an ordered checklist ticked once a day. From [startsAt] it's the
 * one the app opens to; at [nudgeAt] (if set) the phone reminds you once, if
 * it isn't done.
 */
data class Routine(
    val id: Long,
    val name: String,
    val startsAt: LocalTime,
    val nudgeAt: LocalTime?,
    val items: List<Item>,
)

data class DayItem(val id: Long, val name: String, val done: Boolean)

/** A routine on one day: what's ticked, and whether it's set aside ("not today"). */
data class DayRoutine(
    val id: Long,
    val name: String,
    val startsAt: LocalTime,
    val nudgeAt: LocalTime?,
    val off: Boolean,
    val items: List<DayItem>,
) {
    val doneCount: Int get() = items.count { it.done }

    /** Every item ticked (and there's at least one). */
    val finished: Boolean get() = items.isNotEmpty() && items.all { it.done }

    /** Nothing left to remind about: finished, or set aside. */
    val settled: Boolean get() = off || finished
}

/**
 * A day's routines (GET /api/today). [day] is the user's day, which starts
 * at their day_starts_at (04:00), not midnight.
 */
data class Today(
    val day: LocalDate,
    val currentRoutineId: Long,
    val routines: List<DayRoutine>,
    /** When the user's day starts (04:00 by default); routines are in the day's order from it. */
    val dayStartsAt: LocalTime = LocalTime.of(4, 0),
) {
    val current: DayRoutine? get() = routines.firstOrNull { it.id == currentRoutineId } ?: routines.firstOrNull()

    /** The user's day at [now] (their local time): it starts at [dayStartsAt], not midnight. */
    fun dayAt(now: LocalDateTime): LocalDate = now.minusMinutes(minutes(dayStartsAt).toLong()).toLocalDate()

    /**
     * The routine whose time it is at [now], worked out here as the server
     * does: the last to have started, or the first before any has. The widget
     * uses it between fetches.
     */
    fun currentAt(now: LocalDateTime): DayRoutine? {
        if (routines.isEmpty()) return null
        val start = minutes(dayStartsAt)
        val at = (minutes(now.toLocalTime()) - start + 1440) % 1440
        return routines.lastOrNull { (minutes(it.startsAt) - start + 1440) % 1440 <= at } ?: routines.first()
    }

    /** As it is at [now]: on a new day, the same routines with nothing ticked or set aside yet. */
    fun asOf(now: LocalDateTime): Today {
        val d = dayAt(now)
        if (d <= day) return this
        return copy(day = d, routines = routines.map { r -> r.copy(off = false, items = r.items.map { it.copy(done = false) }) })
    }

    private fun minutes(t: LocalTime) = t.hour * 60 + t.minute
}

data class DayResult(val day: LocalDate, val done: Int, val total: Int, val off: Boolean) {
    val all: Boolean get() = total > 0 && done == total
}

data class Missed(val itemId: Long, val name: String, val missed: Int, val of: Int)

data class RoutineHistory(val id: Long, val name: String, val days: List<DayResult>, val mostMissed: List<Missed>)

data class History(val from: LocalDate, val to: LocalDate, val routines: List<RoutineHistory>)

/** When a day starts, and in which time zone. */
data class DaySettings(val timeZone: String, val dayStartsAt: LocalTime)
