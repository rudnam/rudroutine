package com.rudnam.routine.core.data.local

import com.rudnam.routine.core.database.model.CheckEntity
import com.rudnam.routine.core.database.model.DayOffEntity
import com.rudnam.routine.core.database.model.ItemEntity
import com.rudnam.routine.core.database.model.RoutineEntity
import com.rudnam.routine.core.database.model.SettingsEntity
import com.rudnam.routine.core.database.model.WeekdayChangeEntity
import com.rudnam.routine.core.model.DayItem
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.Habit
import com.rudnam.routine.core.model.HabitDay
import com.rudnam.routine.core.model.HabitHistory
import com.rudnam.routine.core.model.HabitMove
import com.rudnam.routine.core.model.HabitRoutine
import com.rudnam.routine.core.model.Habits
import com.rudnam.routine.core.model.Item
import com.rudnam.routine.core.model.PastHabit
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.model.Today
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

// Days, worked out on the phone from what it keeps, as the server works
// them out (internal/routine: day.go, store.go's Day, habits.go's Habits), so the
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

/** A routine's weekday mask on [day], given its mask now and its [changes] (oldest first). */
internal fun maskOn(now: Int, changes: List<WeekdayChangeEntity>, day: LocalDate): Int {
    val d = day.toString()
    return changes.firstOrNull { d < it.day }?.weekdays ?: now
}

/**
 * History by habit from [from] to [to] (inclusive), as the server's
 * (internal/routine/habits.go): each item, followed across the routines it
 * moved between, with each day done, missed or nothing expected, as it was
 * then; and the habits taken out in the last year. [today] is the user's
 * day; [firstDay] the first day anything was ticked or set aside.
 */
internal fun habits(
    c: DayClock,
    routines: List<RoutineEntity>,
    items: List<ItemEntity>,
    checks: List<CheckEntity>,
    daysOff: List<DayOffEntity>,
    weekdayChanges: List<WeekdayChangeEntity>,
    firstDay: LocalDate?,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
): Habits {
    // History starts the day the user started, or on the first day they
    // ticked something, if that's earlier (a day changed afterwards).
    val start = if (firstDay != null && firstDay < c.since) firstDay else c.since
    val routineById = routines.associateBy { it.id }
    val changes = weekdayChanges.groupBy { it.routineId }.mapValues { (_, v) -> v.sortedBy { it.day } }

    // Every item, with the days it was part of its routine: from (inclusive) until (exclusive; null while it still is).
    class Span(val item: ItemEntity, val from: LocalDate, val until: LocalDate?)
    val spans = items.sortedWith(compareBy({ it.position }, { it.id })).map { it ->
        val made = c.dayOf(it.createdAt)
        var until = it.archivedAt?.let(c::dayOf)
        val routineGone = routineById[it.routineId]?.archivedAt?.let(c::dayOf)
        if (routineGone != null && (until == null || routineGone < until)) until = routineGone
        // One of the routines the user started with: there from the start of their history.
        Span(it, if (made > c.since) made else start, until)
    }
    val checked = checks.filter { it.done }.map { it.itemId to it.day }.toSet()
    val off = daysOff.filter { it.off }.map { it.routineId to it.day }.toSet()

    // A habit is an item that no other follows, with the items it follows.
    val byUid = spans.associateBy { it.item.uid }
    val followed = spans.mapNotNull { it.item.followsUid }.toSet()
    fun chain(head: Span): List<Span> {
        val out = mutableListOf(head)
        val seen = mutableSetOf(head.item.uid)
        var at = head
        while (true) {
            val prev = at.item.followsUid?.takeIf { it !in seen }?.let(byUid::get) ?: break
            seen += prev.item.uid
            out += prev
            at = prev
        }
        return out
    }

    val current = mutableMapOf<Long, MutableList<Habit>>()
    val past = mutableListOf<PastHabit>()
    for (head in spans) {
        if (head.item.uid in followed) continue
        val links = chain(head)
        val until = head.until
        if (until != null) {
            val first = links.minOf { it.from }
            val days = ChronoUnit.DAYS.between(first, until).toInt()
            if (days <= 0 || until.plusDays(PAST_HABITS_FOR) <= today) continue // never had a day, or ended over a year ago
            past += PastHabit(head.item.id, head.item.name, routineById[head.item.routineId]?.name.orEmpty(), first, until.minusDays(1), days)
            continue
        }
        val days = mutableListOf<HabitDay>()
        var done = 0
        var of = 0
        var d = from
        while (d <= to) {
            val ds = d.toString()
            val on = links.lastOrNull { d >= it.from && (it.until == null || d < it.until) }
            val isDone = links.any { (it.item.id to ds) in checked }
            days += if (on == null) {
                HabitDay.None
            } else {
                val r = routineById[on.item.routineId]
                val expected = r != null && onDay(maskOn(r.weekdays, changes[r.id].orEmpty(), d), d) && (r.id to ds) !in off
                when {
                    isDone -> HabitDay.Done.also { done++; of++ }
                    !expected -> HabitDay.None
                    d < today -> HabitDay.Missed.also { of++ }
                    d == today -> HabitDay.Today
                    else -> HabitDay.None
                }
            }
            d = d.plusDays(1)
        }
        current.getOrPut(head.item.routineId) { mutableListOf() } += Habit(head.item.id, head.item.name, days, done, of)
    }
    val live = c.ordered(routines.filter { it.archivedAt == null })
    return Habits(
        from = from,
        to = to,
        routines = live.mapNotNull { r -> current[r.id]?.let { HabitRoutine(r.id, r.name, it) } },
        past = past.sortedByDescending { it.to },
    )
}

/** How long a habit stays in History's past habits after it ended. */
private const val PAST_HABITS_FOR = 365L

private fun onDay(mask: Int, day: LocalDate): Boolean = mask and (1 shl (day.dayOfWeek.value - 1)) != 0

/**
 * The whole history of the habit that item [id] is now (a current item in a
 * routine not deleted), as the server's GET /api/habits/{id}; null if it isn't one.
 */
internal fun habitHistory(
    c: DayClock,
    routines: List<RoutineEntity>,
    items: List<ItemEntity>,
    checks: List<CheckEntity>,
    daysOff: List<DayOffEntity>,
    weekdayChanges: List<WeekdayChangeEntity>,
    firstDay: LocalDate?,
    id: Long,
    today: LocalDate,
): HabitHistory? {
    val routineById = routines.associateBy { it.id }
    val head = items.firstOrNull { it.id == id && it.archivedAt == null } ?: return null
    if (routineById[head.routineId]?.archivedAt != null) return null
    // The items it was, the first first.
    val byUid = items.associateBy { it.uid }
    val links = mutableListOf(head)
    while (true) {
        val prev = links.last().followsUid?.let(byUid::get)?.takeIf { p -> links.none { it.uid == p.uid } } ?: break
        links += prev
    }
    links.reverse()
    val name = { i: ItemEntity -> routineById[i.routineId]?.name.orEmpty() }
    val moves = (1 until links.size).map { HabitMove(c.dayOf(links[it].createdAt), name(links[it - 1]), name(links[it])) }

    // As habits(): one of the routines the user started with was there from the start of their history.
    val start = if (firstDay != null && firstDay < c.since) firstDay else c.since
    val made = c.dayOf(links.first().createdAt)
    // At most three years back (and never after today).
    val from = minOf(maxOf(if (made > c.since && made >= start) made else start, today.minusYears(3)), today)
    val h = habits(c, routines, items, checks, daysOff, weekdayChanges, firstDay, from, today, today)
    val habit = h.routines.flatMap { it.habits }.firstOrNull { it.id == id } ?: return null
    return HabitHistory(id, head.name, name(head), from, today, habit.days, moves)
}
