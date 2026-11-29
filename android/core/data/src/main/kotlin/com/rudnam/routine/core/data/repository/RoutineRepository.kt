package com.rudnam.routine.core.data.repository

import android.content.Context
import androidx.core.content.edit
import com.rudnam.routine.core.common.Dispatcher
import com.rudnam.routine.core.common.RoutineDispatchers
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.EveryDay
import com.rudnam.routine.core.model.History
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.model.Today
import com.rudnam.routine.core.network.RoutineNetworkDataSource
import com.rudnam.routine.core.network.model.NetworkRoutineInput
import com.rudnam.routine.core.network.model.NetworkSettings
import com.rudnam.routine.core.network.model.NetworkToday
import com.rudnam.routine.core.network.model.asClock
import com.rudnam.routine.core.network.model.asModel
import com.rudnam.routine.core.data.sync.Outbox
import com.rudnam.routine.core.data.sync.OutboxScheduler
import com.rudnam.routine.core.data.sync.PendingChange
import com.rudnam.routine.core.network.ApiException
import com.rudnam.routine.core.network.SignedOutException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** How sending the outbox went. */
enum class SyncResult { Done, Offline, SignedOut }

/**
 * The routines: today's (kept on the phone, so the widget and the reminder
 * have something to show offline), other days, the history, and changing
 * them. Ticks and "not today" are offline-first, as RudWallet's records
 * are: they show at once, wait in the outbox, and go to the server as soon
 * as it can be reached (WorkManager tries again until it can). Only a
 * refusal (the item was removed meanwhile, say) takes one back.
 */
interface RoutineRepository {
    /** Today, as last fetched or changed here; null before the first fetch. */
    val today: StateFlow<Today?>

    /** Fetches today again (opening the app, the widget, a reminder due). */
    suspend fun refresh(): Fetched<Today>

    /** Another day, up to 30 back, to tick what was forgotten. */
    suspend fun day(day: LocalDate): Fetched<Today>

    /** Ticks or unticks an item. Saved once it's in the outbox, whether or not the server has it yet. */
    suspend fun setDone(day: LocalDate, itemId: Long, done: Boolean): ChangeResult

    /** "Not today": sets a routine aside for [day], or takes that back. Offline-first, like [setDone]. */
    suspend fun setOff(day: LocalDate, routineId: Long, off: Boolean): ChangeResult

    /** Sends what's waiting in the outbox, oldest first (the outbox worker, and every fetch). */
    suspend fun sendPending(): SyncResult

    suspend fun history(days: Int = 35): Fetched<History>

    /**
     * What the last fetches this run brought, so a page opened again (or fetched ahead
     * by Today) draws at once and then refreshes, instead of showing a spinner. Null
     * before the first fetch; gone when signed out.
     */
    val lastHistory: History? get() = null

    val lastRoutines: List<Routine>? get() = null

    val lastSettings: DaySettings? get() = null

    /** A past day fetched before this run, to show at once while it's fetched again. */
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

    /** Signed out: nothing of this person stays on the phone. */
    fun forget()
}

@Singleton
internal class ServerRoutineRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val network: RoutineNetworkDataSource,
    private val json: Json,
    private val outbox: Outbox,
    private val scheduler: OutboxScheduler,
    @Dispatcher(RoutineDispatchers.IO) private val io: CoroutineDispatcher,
) : RoutineRepository {
    private val prefs = context.getSharedPreferences("today", Context.MODE_PRIVATE)

    // The last today the server sent, kept as its JSON so a new app version reads it the same way.
    private var raw: NetworkToday? = prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString<NetworkToday>(it) }.getOrNull() }

    private val _today = MutableStateFlow(raw?.let { runCatching { it.asModel() }.getOrNull() })
    override val today: StateFlow<Today?> = _today.asStateFlow()

    private fun keep(t: NetworkToday) {
        raw = t
        _today.value = t.asModel()
        prefs.edit { putString(KEY, json.encodeToString(NetworkToday.serializer(), t)) }
    }

    /** Changes the kept today in place, if [day] is it. */
    private fun edit(day: LocalDate, change: (NetworkToday) -> NetworkToday) {
        val t = raw ?: return
        if (t.day != day.toString()) return
        keep(change(t))
    }

    /** [t] with what's still in the outbox for its day on top, so a fetch never undoes a tick not sent yet. */
    private fun withPending(t: NetworkToday): NetworkToday {
        val pending = outbox.all().filter { it.day == t.day }
        if (pending.isEmpty()) return t
        return pending.fold(t) { acc, c -> apply(acc, c) }
    }

    private fun apply(t: NetworkToday, c: PendingChange): NetworkToday = when (c.kind) {
        PendingChange.Kind.Check -> t.copy(routines = t.routines.map { r -> r.copy(items = r.items.map { if (it.id == c.id) it.copy(done = c.on) else it }) })
        PendingChange.Kind.Off -> t.copy(routines = t.routines.map { if (it.id == c.id) it.copy(off = c.on) else it })
    }

    override suspend fun refresh(): Fetched<Today> {
        // What's waiting goes first, so the answer already has it.
        sendPending()
        return fetch(io) { withPending(network.today()).also(::keep).asModel() }
    }

    override suspend fun day(day: LocalDate): Fetched<Today> {
        sendPending()
        return fetch(io) {
            val t = withPending(network.today(day.toString()))
            if (t.day == raw?.day) keep(t)
            t.asModel().also { pastDays[day] = it }
        }
    }

    override suspend fun setDone(day: LocalDate, itemId: Long, done: Boolean) =
        queue(PendingChange(PendingChange.Kind.Check, itemId, day.toString(), done))

    override suspend fun setOff(day: LocalDate, routineId: Long, off: Boolean) =
        queue(PendingChange(PendingChange.Kind.Off, routineId, day.toString(), off))

    /**
     * Shows [c] at once, keeps it in the outbox and tries to send it. Offline,
     * it stays shown and waits (Saved); refused, it's taken back (Refused).
     */
    private suspend fun queue(c: PendingChange): ChangeResult = withContext(io) {
        edit(LocalDate.parse(c.day)) { apply(it, c) }
        outbox.add(c)
        val refused = refusals(c)
        when {
            refused != null -> {
                // The server said no (the item was removed meanwhile, the day is too old): what's true comes back.
                runCatching { network.today() }.getOrNull()?.let { keep(withPending(it)) }
                ChangeResult.Refused(refused)
            }
            else -> ChangeResult.Saved
        }
    }

    /** Sends the outbox; the message if [c] itself was refused. */
    private suspend fun refusals(c: PendingChange): String? {
        var refused: String? = null
        send { change, message -> if (change == c) refused = message }
        return refused
    }

    override suspend fun sendPending(): SyncResult = withContext(io) { send { _, _ -> } }

    /** Sends each change, oldest first; stops at the first that can't reach the server, and has the worker try again. */
    private suspend fun send(onRefused: (PendingChange, String) -> Unit): SyncResult = sendLock.withLock {
        for (c in outbox.all()) {
            try {
                when (c.kind) {
                    PendingChange.Kind.Check -> network.check(c.id, c.day, c.on)
                    PendingChange.Kind.Off -> network.setOff(c.id, c.day, c.on)
                }
                outbox.remove(c)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignedOutException) {
                return@withLock SyncResult.SignedOut
            } catch (e: IOException) {
                scheduler.schedule()
                return@withLock SyncResult.Offline
            } catch (e: ApiException) {
                if (e.status in 400..499) {
                    // It can never succeed (removed meanwhile, too long ago): drop it.
                    outbox.remove(c)
                    onRefused(c, e.message)
                } else {
                    scheduler.schedule()
                    return@withLock SyncResult.Offline
                }
            }
        }
        SyncResult.Done
    }

    private val sendLock = Mutex()

    @Volatile private var keptHistory: History? = null
    @Volatile private var routineList: List<Routine>? = null
    @Volatile private var daySettings: DaySettings? = null
    private val pastDays = ConcurrentHashMap<LocalDate, Today>()

    override val lastHistory: History? get() = keptHistory
    override val lastRoutines: List<Routine>? get() = routineList
    override val lastSettings: DaySettings? get() = daySettings

    override fun lastDay(day: LocalDate): Today? = pastDays[day]

    override suspend fun history(days: Int): Fetched<History> = fetch(io) { network.history(days).asModel().also { keptHistory = it } }

    override suspend fun routines(): Fetched<List<Routine>> = fetch(io) { network.routines().map { it.asModel() }.also { routineList = it } }

    /** A change to the routines themselves: today is fetched again after it, so it shows everywhere. */
    private suspend fun changeRoutines(block: suspend () -> Unit): ChangeResult {
        val result = change(io, block)
        if (result == ChangeResult.Saved) refresh()
        return result
    }

    private fun input(name: String, startsAt: LocalTime, nudgeAt: LocalTime?) = NetworkRoutineInput(name.trim(), startsAt.asClock(), nudgeAt?.asClock())

    override suspend fun createRoutine(name: String, startsAt: LocalTime, nudgeAt: LocalTime?, items: List<String>, weekdays: Set<Int>) =
        changeRoutines {
            val first = items.map { it.trim() }.filter { it.isNotEmpty() }
            network.createRoutine(input(name, startsAt, nudgeAt).copy(items = first.ifEmpty { null }, weekdays = weekdays.sorted()))
        }

    override suspend fun updateRoutine(id: Long, name: String, startsAt: LocalTime, nudgeAt: LocalTime?, weekdays: Set<Int>) =
        changeRoutines { network.updateRoutine(id, input(name, startsAt, nudgeAt).copy(weekdays = weekdays.sorted())) }

    override suspend fun deleteRoutine(id: Long) = changeRoutines { network.deleteRoutine(id) }

    override suspend fun addItem(routineId: Long, name: String) = changeRoutines { network.addItem(routineId, name.trim()) }

    override suspend fun reorderItems(routineId: Long, itemIds: List<Long>) = changeRoutines { network.reorderItems(routineId, itemIds) }

    override suspend fun renameItem(id: Long, name: String) = changeRoutines { network.renameItem(id, name.trim()) }

    override suspend fun removeItem(id: Long) = changeRoutines { network.removeItem(id) }

    override suspend fun settings(): Fetched<DaySettings> = fetch(io) { network.settings().asModel().also { daySettings = it } }

    override suspend fun updateSettings(settings: DaySettings) =
        changeRoutines { network.updateSettings(NetworkSettings(settings.timeZone, settings.dayStartsAt.asClock())) }

    override fun forget() {
        // Signed out: what was waiting goes with the session, as in RudWallet.
        outbox.clear()
        keptHistory = null
        routineList = null
        daySettings = null
        pastDays.clear()
        raw = null
        _today.update { null }
        prefs.edit { remove(KEY) }
    }

    private companion object {
        const val KEY = "today"
    }
}
