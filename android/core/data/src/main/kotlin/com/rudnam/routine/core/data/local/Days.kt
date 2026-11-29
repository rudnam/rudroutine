package com.rudnam.routine.core.data.local

import com.rudnam.routine.core.database.model.CheckEntity
import com.rudnam.routine.core.database.model.DayOffEntity
import com.rudnam.routine.core.database.model.ItemEntity
import com.rudnam.routine.core.database.model.RoutineEntity
import com.rudnam.routine.core.database.model.SettingsEntity
import com.rudnam.routine.core.model.DayItem
import com.rudnam.routine.core.model.DayResult
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.History
import com.rudnam.routine.core.model.Item
import com.rudnam.routine.core.model.Missed
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.model.RoutineHistory
import com.rudnam.routine.core.model.Today
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

// Days, worked out on the phone from what it keeps, as the server works
// them out (internal/routine: day.go, store.go's Day and History), so the
// app shows the same online or not. A day starts at the user's
// day_starts_at (04:00) in their time zone, not at midnight.

/** The user's settings for days, read once. */
internal class DayClock(s: SettingsEntity) {
    val zone: ZoneId = runCatching { ZoneId.of(s.timeZone) }.getOrDefault(ZoneOffset.UTC)
    val dayStart: Int = s.dayStartsAt

    /** The day the user started. */
    val since: LocalDate = runCatching { LocalDate.parse(s.since) }.getOrDefault(LocalDate.MIN)

    /** The user's day that [millis] falls in. */
    fun dayOf(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime().minusMinutes(dayStart.toLong()).toLocalDate()

    /** How far into the user's day [millis] is, in minutes from the day's start. */
    fun minuteOfDay(millis: Long): Int {
        val t = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
        return sinceDayStart(t.hour * 60 + t.minute)
    }

    fun sinceDayStart(minutes: Int): Int = (minutes - dayStart + 1440) % 1440

    /** Routines in the order the day goes through them. */
    fun ordered(routines: List<RoutineEntity>): List<RoutineEntity> =
        routines.sortedWith(compareBy<RoutineEntity>({ sinceDayStart(it.startsAt) }, { it.startsAt }, { it.id }))

    fun settings(): DaySettings = DaySettings(zone.id, clock(dayStart))
}

internal fun clock(minutes: Int): LocalTime = LocalTime.of(minutes / 60, minutes % 60)

internal fun minutes(t: LocalTime): Int = t.hour * 60 + t.minute

/** A weekday mask (bit 0 Monday) as ISO day numbers, 1 (Monday) to 7 (Sunday). */
internal fun weekdaySet(mask: Int): Set<Int> = (1..7).filter { mask and (1 shl (it - 1)) != 0 }.toSet()

internal fun weekdayMask(days: Set<Int>): Int = days.filter { it in 1..7 }.fold(0) { m, d -> m or (1 shl (d - 1)) }

internal fun RoutineEntity.on(day: LocalDate): Boolean = weekdays and (1 shl (day.dayOfWeek.value - 1)) != 0

/** Each routine's items now, in order (not those taken out). */
private fun liveItems(items: List<ItemEntity>): Map<Long, List<ItemEntity>> =
    items.filter { it.archivedAt == null }.sortedWith(compareBy({ it.position }, { it.id })).groupBy { it.routineId }

/** The user's routines, each with its items in order, in the day's order. */
internal fun routineList(c: DayClock, routines: List<RoutineEntity>, items: List<ItemEntity>): List<Routine> {
    val live = liveItems(items)
    return c.ordered(routines).map { it.asRoutine(live[it.id].orEmpty()) }
}

private fun RoutineEntity.asRoutine(items: List<ItemEntity>) =
    Routine(id, name, clock(startsAt), nudgeAt?.let(::clock), items.map { Item(it.id, it.name) }, weekdaySet(weekdays))

/**
 * A day's routines (those on its day of the week), with what was ticked and
 * set aside, the ones resting that day, and the routine whose time it is at
 * [nowMillis].
 */
internal fun dayView(
    c: DayClock,
    day: LocalDate,
    routines: List<RoutineEntity>,
    items: List<ItemEntity>,
    checks: List<CheckEntity>,
    daysOff: List<DayOffEntity>,
    nowMillis: Long,
): Today {
    val d = day.toString()
    val live = liveItems(items)
    val done = checks.filter { it.day == d && it.done }.map { it.itemId }.toSet()
    val off = daysOff.filter { it.day == d && it.off }.map { it.routineId }.toSet()
    val all = c.ordered(routines)
    val on = all.filter { it.on(day) }
    val shown = on.map { r ->
        DayRoutine(
            id = r.id,
            name = r.name,
            startsAt = clock(r.startsAt),
            nudgeAt = r.nudgeAt?.let(::clock),
            off = r.id in off,
            items = live[r.id].orEmpty().map { DayItem(it.id, it.name, it.id in done) },
            weekdays = weekdaySet(r.weekdays),
        )
    }
    // The last routine to have started; before the first starts, the first.
    val now = c.minuteOfDay(nowMillis)
    val current = on.lastOrNull { c.sinceDayStart(it.startsAt) <= now } ?: on.firstOrNull()
    return Today(
        day = day,
        currentRoutineId = current?.id ?: 0,
        routines = shown,
        dayStartsAt = clock(c.dayStart),
        resting = all.filterNot { it.on(day) }.map { it.asRoutine(live[it.id].orEmpty()) },
    )
}

/**
 * The history from [from0] to [to] (inclusive), as the server's: each day's
 * done and total per routine, and the items missed most. [today] shows, but
 * doesn't count as missed while it's still going. [firstDay] is the first
 * day anything was ticked or set aside.
 */
internal fun history(
    c: DayClock,
    routines: List<RoutineEntity>,
    items: List<ItemEntity>,
    checks: List<CheckEntity>,
    daysOff: List<DayOffEntity>,
    firstDay: LocalDate?,
    from0: LocalDate,
    to: LocalDate,
    today: LocalDate,
): History {
    // History starts the day the user started, or on the first day they
    // ticked something, if that's earlier (a day changed afterwards).
    val start = if (firstDay != null && firstDay < c.since) firstDay else c.since
    val from = if (from0 < start) start else from0

    // Every item, taken out or not, with the days it was part of its routine.
    class Span(val item: ItemEntity, val from: LocalDate, val until: LocalDate?)
    val spans = items.sortedWith(compareBy({ it.position }, { it.id })).map { it ->
        val made = c.dayOf(it.createdAt)
        // One of the routines the user started with: there from the start of their history.
        Span(it, if (made > c.since) made else start, it.archivedAt?.let(c::dayOf))
    }
    val checked = checks.filter { it.done }.map { it.itemId to it.day }.toSet()
    val off = daysOff.filter { it.off }.map { it.routineId to it.day }.toSet()

    val out = c.ordered(routines).map { r ->
        val days = mutableListOf<DayResult>()
        val missed = LinkedHashMap<Long, Missed>()
        var d = from
        while (d <= to) {
            val ds = d.toString()
            val rest = !r.on(d)
            val setAside = rest || (r.id to ds) in off
            var done = 0
            var total = 0
            for (s in spans) {
                if (s.item.routineId != r.id || d < s.from || (s.until != null && d >= s.until)) continue
                total++
                val isDone = (s.item.id to ds) in checked
                if (isDone) done++
                if (setAside || d >= today) continue
                val m = missed[s.item.id] ?: Missed(s.item.id, s.item.name, 0, 0)
                missed[s.item.id] = m.copy(missed = m.missed + if (isDone) 0 else 1, of = m.of + 1)
            }
            days += DayResult(d, done, total, setAside, rest)
            d = d.plusDays(1)
        }
        RoutineHistory(r.id, r.name, days, missed.values.filter { it.missed > 0 }.sortedByDescending { it.missed }.take(3))
    }
    return History(from, to, out)
}
