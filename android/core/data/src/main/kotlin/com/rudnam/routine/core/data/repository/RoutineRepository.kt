package com.rudnam.routine.core.data.repository

import android.content.Context
import androidx.core.content.edit
import com.rudnam.routine.core.common.Dispatcher
import com.rudnam.routine.core.common.RoutineDispatchers
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.History
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.model.Today
import com.rudnam.routine.core.network.RoutineNetworkDataSource
import com.rudnam.routine.core.network.model.NetworkRoutineInput
import com.rudnam.routine.core.network.model.NetworkSettings
import com.rudnam.routine.core.network.model.NetworkToday
import com.rudnam.routine.core.network.model.asClock
import com.rudnam.routine.core.network.model.asModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The routines: today's (kept on the phone, so the widget and the reminder
 * have something to show offline), other days, the history, and changing
 * them. Ticks show at once and go to the server; if it can't be reached,
 * they're taken back and the result says so.
 */
interface RoutineRepository {
    /** Today, as last fetched or changed here; null before the first fetch. */
    val today: StateFlow<Today?>

    /** Fetches today again (opening the app, the widget, a reminder due). */
    suspend fun refresh(): Fetched<Today>

    /** Another day, up to 30 back, to tick what was forgotten. */
    suspend fun day(day: LocalDate): Fetched<Today>

    suspend fun setDone(day: LocalDate, itemId: Long, done: Boolean): ChangeResult

    /** "Not today": sets a routine aside for [day], or takes that back. */
    suspend fun setOff(day: LocalDate, routineId: Long, off: Boolean): ChangeResult

    suspend fun history(days: Int = 35): Fetched<History>

    suspend fun routines(): Fetched<List<Routine>>

    suspend fun createRoutine(name: String, startsAt: LocalTime, nudgeAt: LocalTime?): ChangeResult

    suspend fun updateRoutine(id: Long, name: String, startsAt: LocalTime, nudgeAt: LocalTime?): ChangeResult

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

    override suspend fun refresh(): Fetched<Today> = fetch(io) { network.today().also(::keep).asModel() }

    override suspend fun day(day: LocalDate): Fetched<Today> = fetch(io) {
        val t = network.today(day.toString())
        if (t.day == raw?.day) keep(t)
        t.asModel()
    }

    override suspend fun setDone(day: LocalDate, itemId: Long, done: Boolean): ChangeResult {
        val before = raw
        edit(day) { t -> t.copy(routines = t.routines.map { r -> r.copy(items = r.items.map { if (it.id == itemId) it.copy(done = done) else it }) }) }
        val result = change(io) { network.check(itemId, day.toString(), done) }
        if (result != ChangeResult.Saved) before?.let(::keep)
        return result
    }

    override suspend fun setOff(day: LocalDate, routineId: Long, off: Boolean): ChangeResult {
        val before = raw
        edit(day) { t -> t.copy(routines = t.routines.map { if (it.id == routineId) it.copy(off = off) else it }) }
        val result = change(io) { network.setOff(routineId, day.toString(), off) }
        if (result != ChangeResult.Saved) before?.let(::keep)
        return result
    }

    override suspend fun history(days: Int): Fetched<History> = fetch(io) { network.history(days).asModel() }

    override suspend fun routines(): Fetched<List<Routine>> = fetch(io) { network.routines().map { it.asModel() } }

    /** A change to the routines themselves: today is fetched again after it, so it shows everywhere. */
    private suspend fun changeRoutines(block: suspend () -> Unit): ChangeResult {
        val result = change(io, block)
        if (result == ChangeResult.Saved) refresh()
        return result
    }

    private fun input(name: String, startsAt: LocalTime, nudgeAt: LocalTime?) = NetworkRoutineInput(name.trim(), startsAt.asClock(), nudgeAt?.asClock())

    override suspend fun createRoutine(name: String, startsAt: LocalTime, nudgeAt: LocalTime?) =
        changeRoutines { network.createRoutine(input(name, startsAt, nudgeAt)) }

    override suspend fun updateRoutine(id: Long, name: String, startsAt: LocalTime, nudgeAt: LocalTime?) =
        changeRoutines { network.updateRoutine(id, input(name, startsAt, nudgeAt)) }

    override suspend fun deleteRoutine(id: Long) = changeRoutines { network.deleteRoutine(id) }

    override suspend fun addItem(routineId: Long, name: String) = changeRoutines { network.addItem(routineId, name.trim()) }

    override suspend fun reorderItems(routineId: Long, itemIds: List<Long>) = changeRoutines { network.reorderItems(routineId, itemIds) }

    override suspend fun renameItem(id: Long, name: String) = changeRoutines { network.renameItem(id, name.trim()) }

    override suspend fun removeItem(id: Long) = changeRoutines { network.removeItem(id) }

    override suspend fun settings(): Fetched<DaySettings> = fetch(io) { network.settings().asModel() }

    override suspend fun updateSettings(settings: DaySettings) =
        changeRoutines { network.updateSettings(NetworkSettings(settings.timeZone, settings.dayStartsAt.asClock())) }

    override fun forget() {
        raw = null
        _today.update { null }
        prefs.edit { remove(KEY) }
    }

    private companion object {
        const val KEY = "today"
    }
}
