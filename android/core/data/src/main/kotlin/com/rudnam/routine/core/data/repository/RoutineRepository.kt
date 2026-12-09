package com.rudnam.routine.core.data.repository

import androidx.room.withTransaction
import com.rudnam.routine.core.common.ApplicationScope
import com.rudnam.routine.core.common.Dispatcher
import com.rudnam.routine.core.common.RoutineDispatchers
import com.rudnam.routine.core.data.local.DayClock
import com.rudnam.routine.core.data.local.dayView
import com.rudnam.routine.core.data.local.habitHistory
import com.rudnam.routine.core.data.local.habits
import com.rudnam.routine.core.data.local.minutes
import com.rudnam.routine.core.data.local.routineList
import com.rudnam.routine.core.data.local.weekdayMask
import com.rudnam.routine.core.data.sync.LegacyOutbox
import com.rudnam.routine.core.data.sync.OutboxScheduler
import com.rudnam.routine.core.data.sync.Syncer
import com.rudnam.routine.core.database.RoutineDatabase
import com.rudnam.routine.core.database.model.CheckEntity
import com.rudnam.routine.core.database.model.DayOffEntity
import com.rudnam.routine.core.database.model.DeletedRoutineEntity
import com.rudnam.routine.core.database.model.ItemEntity
import com.rudnam.routine.core.database.model.RoutineEntity
import com.rudnam.routine.core.database.model.WeekdayChangeEntity
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.EveryDay
import com.rudnam.routine.core.model.HabitHistory
import com.rudnam.routine.core.model.Habits
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.model.Today
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** How a sync went. */
enum class SyncResult { Done, Offline, SignedOut }

/**
 * The routines: today's, other days, the history, and changing them, all
 * from the phone's own copy (core:database), so everything works offline.
 * A change is saved here at once and goes to the server with the next sync
 * (Syncer; WorkManager tries until it can), which also brings what changed
 * on the website or through Claude.
 */
interface RoutineRepository {
    /** Today, as the phone has it; null before the routines have reached the phone. */
    val today: StateFlow<Today?>

    /** Syncs, then works out today again (opening the app, the widget, a reminder due). */
    suspend fun refresh(): Fetched<Today>

    /** Another day, up to 30 back, to tick what was forgotten. */
    suspend fun day(day: LocalDate): Fetched<Today>

    /** Ticks or unticks an item. Saved here at once, and synced. */
    suspend fun setDone(day: LocalDate, itemId: Long, done: Boolean): ChangeResult

    /** "Not today": sets a routine aside for [day], or takes that back. */
    suspend fun setOff(day: LocalDate, routineId: Long, off: Boolean): ChangeResult

    /** Syncs with the server: sends what's waiting and takes in what changed there. */
    suspend fun sendPending(): SyncResult

    /** History by habit, from the last [days] days (as GET /api/habits). */
    suspend fun history(days: Int = 30): Fetched<Habits>

    /** The whole history of the habit that item [id] is now (as GET /api/habits/{id}); [Fetched.Problem] if it isn't one. */
    suspend fun habit(id: Long): Fetched<HabitHistory>

    /**
     * What was last worked out, so a page opened again draws at once and then
     * refreshes, instead of showing a spinner. Null at first; gone when signed out.
     */
    val lastHistory: Habits? get() = null

    val lastRoutines: List<Routine>? get() = null

    val lastSettings: DaySettings? get() = null

    /** A past day worked out before, to show at once. */
    fun lastDay(day: LocalDate): Today? = null

    suspend fun routines(): Fetched<List<Routine>>

    /** A new routine on [weekdays] (1 Monday … 7 Sunday), with its first [items] in order. */
    suspend fun createRoutine(
        name: String,
        startsAt: LocalTime,
        nudgeAt: LocalTime?,
        items: List<String> = emptyList(),
        weekdays: Set<Int> = EveryDay,
    ): ChangeResult

    suspend fun updateRoutine(id: Long, name: String, startsAt: LocalTime, nudgeAt: LocalTime?, weekdays: Set<Int>): ChangeResult

    suspend fun deleteRoutine(id: Long): ChangeResult

    suspend fun addItem(routineId: Long, name: String): ChangeResult

    suspend fun reorderItems(routineId: Long, itemIds: List<Long>): ChangeResult

    suspend fun renameItem(id: Long, name: String): ChangeResult

    suspend fun removeItem(id: Long): ChangeResult

    suspend fun settings(): Fetched<DaySettings>

    suspend fun updateSettings(settings: DaySettings): ChangeResult

    /** Signed out: nothing of this person stays on the phone. Not on the main thread. */
    fun forget()
}

@Singleton
internal class LocalRoutineRepository @Inject constructor(
    private val db: RoutineDatabase,
    private val syncer: Syncer,
    private val scheduler: OutboxScheduler,
    private val legacy: LegacyOutbox,
    private val clock: Clock,
    @Dispatcher(RoutineDispatchers.IO) private val io: CoroutineDispatcher,
    @ApplicationScope scope: CoroutineScope,
) : RoutineRepository {
    private val dao = db.routineDao()

    init {
        // Today from the phone's database as soon as the app starts, before any screen asks.
        scope.launch(io) { recompute() }
    }

    private val _today = MutableStateFlow<Today?>(null)
    override val today: StateFlow<Today?> = _today.asStateFlow()

    @Volatile private var keptHistory: Habits? = null
    @Volatile private var routineList: List<Routine>? = null
    @Volatile private var daySettings: DaySettings? = null
    private val pastDays = ConcurrentHashMap<LocalDate, Today>()

    override val lastHistory: Habits? get() = keptHistory
    override val lastRoutines: List<Routine>? get() = routineList
    override val lastSettings: DaySettings? get() = daySettings

    override fun lastDay(day: LocalDate): Today? = pastDays[day]

    /** Changes get times that only go forward, so the later of two is always the later. */
    private var lastStamp = 0L

    @Synchronized
    private fun stamp(): Long = maxOf(clock.millis(), lastStamp + 1).also { lastStamp = it }

    private suspend fun dayClock(): DayClock? = dao.settings()?.let(::DayClock)

    /** Works today out again from what's on the phone. */
    private suspend fun recompute(): Today? {
        val c = dayClock() ?: return null.also { _today.value = null }
        val now = clock.millis()
        val day = c.dayOf(now).toString()
        return dayView(c, c.dayOf(now), dao.routines(), dao.items(), dao.checks(day, day), dao.daysOff(day, day), now)
            .also { _today.value = it }
    }

    private suspend fun <T> local(block: suspend (DayClock) -> T): Fetched<T> = withContext(io) {
        val c = dayClock() ?: return@withContext Fetched.Offline // the routines haven't reached the phone yet
        Fetched.Done(block(c))
    }

    /** Makes a change here, then shows it everywhere and has it synced. */
    private suspend fun change(block: suspend () -> String?): ChangeResult = withContext(io) {
        val refused = db.withTransaction { block() }
        if (refused != null) return@withContext ChangeResult.Refused(refused)
        recompute()
        scheduler.schedule()
        ChangeResult.Saved
    }

    override suspend fun refresh(): Fetched<Today> = withContext(io) {
        recompute() // what the phone has shows at once (a new day, say); the sync then brings the rest
        val synced = sendPending()
        scheduler.keepInStep()
        _today.value?.let { Fetched.Done(it) } ?: if (synced == SyncResult.SignedOut) Fetched.SignedOut else Fetched.Offline
    }

    override suspend fun sendPending(): SyncResult = withContext(io) {
        syncer.sync().also {
            recompute()
            if (it == SyncResult.Offline) scheduler.schedule()
        }
    }

    override suspend fun day(day: LocalDate): Fetched<Today> = local { c ->
        val d = day.toString()
        dayView(c, day, dao.routines(), dao.items(), dao.checks(d, d), dao.daysOff(d, d), clock.millis()).also { pastDays[day] = it }
    }

    override suspend fun setDone(day: LocalDate, itemId: Long, done: Boolean) = change {
        if (dao.item(itemId) == null) return@change NO_ITEM
        dao.upsertCheck(CheckEntity(itemId, day.toString(), done, stamp(), dirty = true))
        null
    }.also { if (it == ChangeResult.Saved) pastDays.remove(day) }

    override suspend fun setOff(day: LocalDate, routineId: Long, off: Boolean) = change {
        if (dao.routine(routineId) == null) return@change NO_ROUTINE
        dao.upsertDayOff(DayOffEntity(routineId, day.toString(), off, stamp(), dirty = true))
        null
    }.also { if (it == ChangeResult.Saved) pastDays.remove(day) }

    override suspend fun history(days: Int): Fetched<Habits> = local { c ->
        val today = c.dayOf(clock.millis())
        val from = today.minusDays((days - 1).toLong())
        val (f, t) = from.toString() to today.toString()
        habits(
            c, dao.allRoutines(), dao.items(), dao.checks(f, t), dao.daysOff(f, t), dao.weekdayChanges(),
            dao.firstDay()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }, from, today, today,
        ).also { keptHistory = it }
    }

    override suspend fun habit(id: Long): Fetched<HabitHistory> {
        val found = local { c ->
            val today = c.dayOf(clock.millis())
            // Every day it could have: from the earliest there is.
            val first = dao.firstDay()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val from = maxOf(listOfNotNull(first, c.since).min(), today.minusYears(3)).toString()
            habitHistory(
                c, dao.allRoutines(), dao.items(), dao.checks(from, today.toString()), dao.daysOff(from, today.toString()),
                dao.weekdayChanges(), first, id, today,
            )
        }
        return when (found) {
            is Fetched.Done -> found.value?.let { Fetched.Done(it) } ?: Fetched.Failed("no such habit")
            Fetched.Offline -> Fetched.Offline
            Fetched.SignedOut -> Fetched.SignedOut
            is Fetched.Failed -> found
        }
    }

    override suspend fun routines(): Fetched<List<Routine>> = local { c -> routineList(c, dao.routines(), dao.items()).also { routineList = it } }

    override suspend fun createRoutine(name: String, startsAt: LocalTime, nudgeAt: LocalTime?, items: List<String>, weekdays: Set<Int>) = change {
        val clean = cleanName(name) ?: return@change BAD_NAME
        val first = items.map { it.trim() }.filter { it.isNotEmpty() }
        if (first.size > MAX_NEW_ITEMS) return@change "a new routine can have up to $MAX_NEW_ITEMS items"
        val names = first.map { cleanName(it) ?: return@change BAD_NAME }
        val mask = weekdayMask(weekdays).takeIf { it != 0 } ?: return@change NO_DAYS
        val now = stamp()
        val id = dao.insertRoutine(RoutineEntity(uid = uid(), name = clean, startsAt = minutes(startsAt), nudgeAt = nudgeAt?.let(::minutes), weekdays = mask, createdAt = now, changedAt = now, dirty = true))
        names.forEachIndexed { i, n -> dao.insertItem(ItemEntity(uid = uid(), routineId = id, name = n, position = i, createdAt = now, archivedAt = null, changedAt = now, dirty = true)) }
        null
    }

    override suspend fun updateRoutine(id: Long, name: String, startsAt: LocalTime, nudgeAt: LocalTime?, weekdays: Set<Int>) = change {
        val r = dao.routine(id) ?: return@change NO_ROUTINE
        val clean = cleanName(name) ?: return@change BAD_NAME
        val mask = weekdayMask(weekdays).takeIf { it != 0 } ?: return@change NO_DAYS
        val now = stamp()
        if (mask != r.weekdays) {
            // From today on: the days before keep the days it had (the server keeps the same).
            dayClock()?.let { c -> dao.addWeekdayChange(WeekdayChangeEntity(id, c.dayOf(now).toString(), r.weekdays)) }
        }
        dao.upsertRoutine(r.copy(name = clean, startsAt = minutes(startsAt), nudgeAt = nudgeAt?.let(::minutes), weekdays = mask, changedAt = now, dirty = true))
        null
    }

    override suspend fun deleteRoutine(id: Long) = change {
        val r = dao.routine(id) ?: return@change NO_ROUTINE
        // Archived, not deleted: its items' days stay in History. The server is told as of a deletion, and archives it too.
        dao.addDeleted(DeletedRoutineEntity(r.uid))
        dao.upsertRoutine(r.copy(archivedAt = stamp()))
        null
    }

    override suspend fun addItem(routineId: Long, name: String) = change {
        dao.routine(routineId) ?: return@change NO_ROUTINE
        val clean = cleanName(name) ?: return@change BAD_NAME
        val next = (dao.items().filter { it.routineId == routineId }.maxOfOrNull { it.position } ?: -1) + 1
        val now = stamp()
        dao.insertItem(ItemEntity(uid = uid(), routineId = routineId, name = clean, position = next, createdAt = now, archivedAt = null, changedAt = now, dirty = true))
        null
    }

    override suspend fun reorderItems(routineId: Long, itemIds: List<Long>) = change {
        dao.routine(routineId) ?: return@change NO_ROUTINE
        val items = dao.liveItems(routineId).associateBy { it.id }
        if (itemIds.size != items.size || itemIds.toSet() != items.keys) return@change ITEMS_CHANGED
        itemIds.forEachIndexed { i, id ->
            val it = items.getValue(id)
            if (it.position != i) dao.upsertItem(it.copy(position = i, changedAt = stamp(), dirty = true))
        }
        null
    }

    override suspend fun renameItem(id: Long, name: String) = change {
        val it = dao.item(id)?.takeIf { it.archivedAt == null } ?: return@change NO_ITEM
        val clean = cleanName(name) ?: return@change BAD_NAME
        dao.upsertItem(it.copy(name = clean, changedAt = stamp(), dirty = true))
        null
    }

    override suspend fun removeItem(id: Long) = change {
        val it = dao.item(id)?.takeIf { it.archivedAt == null } ?: return@change NO_ITEM
        // Taken out, not deleted: past days and the history keep it.
        val now = stamp()
        dao.upsertItem(it.copy(archivedAt = now, changedAt = now, dirty = true))
        null
    }

    override suspend fun settings(): Fetched<DaySettings> = local { c -> c.settings().also { daySettings = it } }

    override suspend fun updateSettings(settings: DaySettings) = change {
        val here = dao.settings() ?: return@change NOT_YET
        if (runCatching { ZoneId.of(settings.timeZone) }.isFailure) return@change "time_zone must be a time zone name, such as Asia/Tokyo"
        val start = minutes(settings.dayStartsAt)
        if (start > 12 * 60) return@change "day_starts_at must be a time from 00:00 to 12:00"
        dao.upsertSettings(here.copy(timeZone = settings.timeZone, dayStartsAt = start, changedAt = stamp(), dirty = true))
        null
    }.also { if (it == ChangeResult.Saved) daySettings = settings }

    override fun forget() {
        // Signed out: the routines, and anything not synced yet, go with the session (as in RudWallet).
        scheduler.cancel()
        db.clearAllTables()
        legacy.clear()
        keptHistory = null
        routineList = null
        daySettings = null
        pastDays.clear()
        _today.value = null
    }

    private fun uid() = UUID.randomUUID().toString()

    /** As the server's cleanName: trimmed, 1 to 60 characters. */
    private fun cleanName(s: String): String? = s.trim().takeIf { it.isNotEmpty() && it.codePointCount(0, it.length) <= MAX_NAME }

    // The server's words for the same refusals, so ServerText translates them.
    private companion object {
        const val MAX_NAME = 60
        const val MAX_NEW_ITEMS = 50
        const val BAD_NAME = "a name must be 1 to $MAX_NAME characters"
        const val NO_ROUTINE = "no such routine"
        const val NO_ITEM = "no such item"
        const val NO_DAYS = "a routine needs at least one day of the week"
        const val ITEMS_CHANGED = "the routine's items have changed; reload and try again"
        const val NOT_YET = "not found"
    }
}
