package com.rudnam.routine.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Who is signed in, as the server says (GET /api/me). */
data class Me(val email: String, val hasPassword: Boolean, val demo: Boolean, val confirmEmail: Boolean)

/** The ways the server offers to sign in. */
data class AuthOptions(val google: Boolean, val demo: Boolean, val reset: Boolean)

data class Item(val id: Long, val name: String)

/** Every day of the week, as the API numbers them: 1 (Monday) to 7 (Sunday), as [DayOfWeek.getValue]. */
val EveryDay: Set<Int> = (1..7).toSet()

/** Whether [weekdays] (1 Monday … 7 Sunday) include [day]'s day of the week. */
fun onDay(weekdays: Set<Int>, day: LocalDate): Boolean = day.dayOfWeek.value in weekdays

/**
 * A routine: an ordered checklist ticked once a day. From [startsAt] it's the
 * one the app opens to, and, with [nudgeAt] set (to the start), the phone
 * reminds you then, unless it's done. It's on the days of the week in [weekdays] only.
 */
data class Routine(
    val id: Long,
    val name: String,
    val startsAt: LocalTime,
    val nudgeAt: LocalTime?,
    val items: List<Item>,
    val weekdays: Set<Int> = EveryDay,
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
    val weekdays: Set<Int> = EveryDay,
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
    /** The routines not on [day]'s day of the week. */
    val resting: List<Routine> = emptyList(),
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

    /**
     * As it is at [now]: on a new day, the routines on that day of the week
     * (from today's and the resting ones) with nothing ticked or set aside yet.
     */
    fun asOf(now: LocalDateTime): Today {
        val d = dayAt(now)
        if (d <= day) return this
        val all = routines.map { r -> r.copy(off = false, items = r.items.map { it.copy(done = false) }) } +
            resting.map { r -> DayRoutine(r.id, r.name, r.startsAt, r.nudgeAt, false, r.items.map { DayItem(it.id, it.name, false) }, r.weekdays) }
        val start = minutes(dayStartsAt)
        val on = all.filter { onDay(it.weekdays, d) }.sortedBy { (minutes(it.startsAt) - start + 1440) % 1440 }
        val rest = all.filterNot { onDay(it.weekdays, d) }.map { r -> Routine(r.id, r.name, r.startsAt, r.nudgeAt, r.items.map { Item(it.id, it.name) }, r.weekdays) }
        return copy(day = d, routines = on, resting = rest)
    }

    private fun minutes(t: LocalTime) = t.hour * 60 + t.minute
}

/** A day of a habit: done, expected and not done, today and not done yet, or nothing expected. */
enum class HabitDay { Done, Missed, Today, None }

/**
 * A habit: an item, followed across the routines it moved between ([id] is
 * the item it is now). [days] run from [Habits.from] to [Habits.to]; it was
 * done on [done] of [of] days (today counts once it's done).
 */
data class Habit(val id: Long, val name: String, val days: List<HabitDay>, val done: Int, val of: Int)

data class HabitRoutine(val id: Long, val name: String, val habits: List<Habit>)

/** A habit taken out of its routine, or whose routine was deleted: its first and last days, and how many. */
data class PastHabit(val id: Long, val name: String, val routine: String, val from: LocalDate, val to: LocalDate, val days: Int)

/**
 * History by habit, as the server's (GET /api/habits): the current routines
 * in the day's order with their habits, and the habits taken out in the last
 * year, the latest first. Past days show as they were, whatever changed since.
 */
data class Habits(val from: LocalDate, val to: LocalDate, val routines: List<HabitRoutine>, val past: List<PastHabit>)

/** One habit's every day, from its first ([from]) to today ([to]), as GET /api/habits/{id}; and its moves. */
data class HabitHistory(
    val id: Long,
    val name: String,
    val routine: String,
    val from: LocalDate,
    val to: LocalDate,
    val days: List<HabitDay>,
    val moves: List<HabitMove>,
)

/** On [day], a habit was moved from one routine to another. */
data class HabitMove(val day: LocalDate, val from: String, val to: String)

/**
 * An app (Claude, Claude Code, …) connected to the account over MCP: set up
 * on the website (Settings › Claude), listed and disconnected anywhere.
 */
data class Connection(val id: Long, val name: String, val since: LocalDate, val lastUsed: LocalDate?, val readOnly: Boolean)

/** When a day starts, and in which time zone. */
data class DaySettings(val timeZone: String, val dayStartsAt: LocalTime)
