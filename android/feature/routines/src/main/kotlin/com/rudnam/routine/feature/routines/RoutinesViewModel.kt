package com.rudnam.routine.feature.routines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.model.Item
import com.rudnam.routine.core.model.Routine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

/** Something just taken out, which can still be put back: shown with "Undo". */
sealed interface Removal {
    data class OfItem(val routineId: Long, val item: Item, val index: Int) : Removal

    data class OfRoutine(val routine: Routine) : Removal
}

data class RoutinesUiState(
    val routines: List<Routine>? = null,
    val problem: Boolean = false,
    /** The last change the server refused or couldn't get: why, for the snackbar. */
    val message: String? = null,
    val offline: Boolean = false,
    /** Taken out on the screen, not yet on the server: "Undo" puts it back. */
    val removal: Removal? = null,
)

/**
 * Editing routines. Changes show at once and are sent as they're made
 * (there's no Save); if the server says no, the list is fetched again so
 * it shows what's true. Taking an item or a routine out waits a few seconds
 * for an "Undo" before it's sent; any other change sends it at once.
 */
@HiltViewModel
class RoutinesViewModel @Inject constructor(
    private val repository: RoutineRepository,
) : ViewModel() {
    // What was fetched before (or ahead, by Today) shows at once; load() refreshes it.
    private val _state = MutableStateFlow(RoutinesUiState(routines = repository.lastRoutines))
    val state: StateFlow<RoutinesUiState> = _state.asStateFlow()

    private var removalJob: Job? = null

    fun load() {
        viewModelScope.launch {
            val routines = repository.routines()
            _state.update {
                it.copy(
                    routines = (routines as? Fetched.Done)?.value ?: it.routines,
                    problem = routines !is Fetched.Done && it.routines == null,
                )
            }
        }
    }

    private fun show(change: (List<Routine>) -> List<Routine>) = _state.update { s -> s.copy(routines = s.routines?.let(change)) }

    private fun send(reload: Boolean = false, block: suspend () -> ChangeResult) {
        viewModelScope.launch {
            commitRemoval()
            handle(block(), reload)
        }
    }

    private fun handle(r: ChangeResult, reload: Boolean = false) {
        when (r) {
            ChangeResult.Saved -> if (reload) load()
            is ChangeResult.Refused -> {
                _state.update { it.copy(message = r.message) }
                load()
            }
            else -> {
                _state.update { it.copy(offline = true) }
                load()
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null, offline = false) }

    fun rename(routine: Routine, name: String) = update(routine.copy(name = name.trim()))

    /** A reminder, which is at the start, moves with it. */
    fun setStartsAt(routine: Routine, time: LocalTime) = update(routine.copy(startsAt = time, nudgeAt = routine.nudgeAt?.let { time }))

    /** The reminder, on at the routine's start or off, as on the website. */
    fun setRemind(routine: Routine, on: Boolean) = update(routine.copy(nudgeAt = if (on) routine.startsAt else null))

    /** The days of the week it's on, 1 (Monday) to 7 (Sunday); never none. */
    fun setWeekdays(routine: Routine, days: Set<Int>) {
        if (days.isNotEmpty()) update(routine.copy(weekdays = days))
    }

    private fun update(r: Routine) {
        if (r.name.isBlank()) return
        show { list -> list.map { if (it.id == r.id) r else it } }
        send { repository.updateRoutine(r.id, r.name, r.startsAt, r.nudgeAt, r.weekdays) }
    }

    /**
     * Makes a routine with its first items, all at once. [onResult] gets
     * null once it's saved (and the list has it), or why not: the server's
     * refusal, or [OFFLINE].
     */
    fun createRoutine(name: String, startsAt: LocalTime, nudgeAt: LocalTime?, weekdays: Set<Int>, items: List<String>, onResult: (String?) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch {
            commitRemoval()
            when (val r = repository.createRoutine(name, startsAt, nudgeAt, items, weekdays)) {
                ChangeResult.Saved -> {
                    val routines = repository.routines()
                    _state.update { it.copy(routines = (routines as? Fetched.Done)?.value ?: it.routines) }
                    onResult(null)
                }
                is ChangeResult.Refused -> onResult(r.message)
                else -> onResult(OFFLINE)
            }
        }
    }

    fun deleteRoutine(routine: Routine) {
        show { list -> list.filter { it.id != routine.id } }
        offer(Removal.OfRoutine(routine))
    }

    fun addItem(routine: Routine, name: String) {
        if (name.isBlank()) return
        send(reload = true) { repository.addItem(routine.id, name) }
    }

    fun renameItem(itemId: Long, name: String) {
        if (name.isBlank()) return
        show { list -> list.map { r -> r.copy(items = r.items.map { if (it.id == itemId) it.copy(name = name.trim()) else it }) } }
        send { repository.renameItem(itemId, name) }
    }

    /** Moves the item at [from] to [to]. */
    fun moveItem(routine: Routine, from: Int, to: Int) {
        val current = _state.value.routines?.firstOrNull { it.id == routine.id } ?: return
        val items = current.items.toMutableList()
        if (from !in items.indices || to !in items.indices || from == to) return
        items.add(to, items.removeAt(from))
        show { list -> list.map { if (it.id == routine.id) it.copy(items = items) else it } }
        send { repository.reorderItems(routine.id, items.map { it.id }) }
    }

    fun removeItem(routine: Routine, item: Item) {
        val index = routine.items.indexOfFirst { it.id == item.id }
        show { list -> list.map { r -> if (r.id == routine.id) r.copy(items = r.items.filter { it.id != item.id }) else r } }
        offer(Removal.OfItem(routine.id, item, index))
    }

    /** Shows [removal] with "Undo"; the one before it goes through now. */
    private fun offer(removal: Removal) {
        viewModelScope.launch {
            commitRemoval()
            _state.update { it.copy(removal = removal) }
            removalJob = launch {
                // Only if the screen isn't there to send it when its "Undo" goes away.
                delay(UNDO_FOR + 2_000)
                removalJob = null // so sending it doesn't cancel this very job
                commitRemoval()
            }
        }
    }

    /** "Undo": puts back what was taken out. */
    fun undo() {
        val removal = _state.value.removal ?: return
        removalJob?.cancel()
        _state.update { it.copy(removal = null) }
        when (removal) {
            is Removal.OfItem -> show { list ->
                list.map { r ->
                    if (r.id != removal.routineId) r else r.copy(items = r.items.toMutableList().apply { add(removal.index.coerceIn(0, size), removal.item) })
                }
            }
            is Removal.OfRoutine -> {
                show { list -> list + removal.routine }
                // Back in its place in the day, which the server knows (a day starts at 04:00, not midnight).
                load()
            }
        }
    }

    /** The "Undo" went away without being pressed: send the removal now. */
    fun removalShown(removal: Removal) {
        if (_state.value.removal == removal) viewModelScope.launch { commitRemoval() }
    }

    /** Sends what's waiting to be taken out, if anything. */
    private suspend fun commitRemoval() {
        val removal = _state.value.removal ?: return
        removalJob?.cancel()
        removalJob = null
        _state.update { it.copy(removal = null) }
        handle(
            when (removal) {
                is Removal.OfItem -> repository.removeItem(removal.item.id)
                is Removal.OfRoutine -> repository.deleteRoutine(removal.routine.id)
            },
        )
    }

    companion object {
        /** createRoutine's answer when the server can't be reached. */
        const val OFFLINE = "offline"

        /** How long "Undo" is offered before a removal is sent: 6 seconds, as on the website. */
        const val UNDO_FOR = 6_000L
    }
}
