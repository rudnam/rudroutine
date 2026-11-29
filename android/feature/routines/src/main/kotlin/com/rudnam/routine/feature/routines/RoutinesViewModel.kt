package com.rudnam.routine.feature.routines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.data.repository.UserRepository
import com.rudnam.routine.core.datastore.Appearance
import com.rudnam.routine.core.datastore.UserPreferencesRepository
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.model.Routine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

data class RoutinesUiState(
    val routines: List<Routine>? = null,
    val settings: DaySettings? = null,
    val problem: Boolean = false,
    /** The last change the server refused or couldn't get: why, for the snackbar. */
    val message: String? = null,
    val offline: Boolean = false,
)

/**
 * Editing routines. Changes show at once and are sent as they're made
 * (there's no Save); if the server says no, the list is fetched again so
 * it shows what's true.
 */
@HiltViewModel
class RoutinesViewModel @Inject constructor(
    private val repository: RoutineRepository,
    private val user: UserRepository,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {
    // What was fetched before (or ahead, by Today) shows at once; load() refreshes it.
    private val _state = MutableStateFlow(RoutinesUiState(routines = repository.lastRoutines, settings = repository.lastSettings))
    val state: StateFlow<RoutinesUiState> = _state.asStateFlow()

    val me: StateFlow<Me?> = user.me.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Light, dark, or the phone's: kept on the phone. */
    val appearance: StateFlow<Appearance> =
        preferences.preferences.map { it.appearance }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Appearance.System)

    fun setAppearance(appearance: Appearance) {
        viewModelScope.launch { preferences.setAppearance(appearance) }
    }

    /** The phone's own time zone, which days can follow. */
    val deviceZone: String = ZoneId.systemDefault().id

    fun load() {
        viewModelScope.launch {
            val routines = repository.routines()
            val settings = repository.settings()
            _state.update {
                it.copy(
                    routines = (routines as? Fetched.Done)?.value ?: it.routines,
                    settings = (settings as? Fetched.Done)?.value ?: it.settings,
                    problem = routines !is Fetched.Done && it.routines == null,
                )
            }
        }
    }

    private fun show(change: (List<Routine>) -> List<Routine>) = _state.update { s -> s.copy(routines = s.routines?.let(change)) }

    private fun send(reload: Boolean = false, block: suspend () -> ChangeResult) {
        viewModelScope.launch {
            when (val r = block()) {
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
    }

    fun messageShown() = _state.update { it.copy(message = null, offline = false) }

    fun rename(routine: Routine, name: String) = update(routine.copy(name = name.trim()))

    fun setStartsAt(routine: Routine, time: LocalTime) = update(routine.copy(startsAt = time))

    /** null turns the reminder off; the screen turns it on an hour after the routine shows, as the website does. */
    fun setNudge(routine: Routine, time: LocalTime?) = update(routine.copy(nudgeAt = time))

    private fun update(r: Routine) {
        if (r.name.isBlank()) return
        show { list -> list.map { if (it.id == r.id) r else it } }
        send { repository.updateRoutine(r.id, r.name, r.startsAt, r.nudgeAt) }
    }

    /**
     * Makes a routine with its first items, all at once. [onResult] gets
     * null once it's saved (and the list has it), or why not: the server's
     * refusal, or [OFFLINE].
     */
    fun createRoutine(name: String, startsAt: LocalTime, nudgeAt: LocalTime?, items: List<String>, onResult: (String?) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch {
            when (val r = repository.createRoutine(name, startsAt, nudgeAt, items)) {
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
        send { repository.deleteRoutine(routine.id) }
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

    fun moveItem(routine: Routine, index: Int, by: Int) {
        val items = routine.items.toMutableList()
        val to = index + by
        if (to !in items.indices) return
        items.add(to, items.removeAt(index))
        show { list -> list.map { if (it.id == routine.id) it.copy(items = items) else it } }
        send { repository.reorderItems(routine.id, items.map { it.id }) }
    }

    fun removeItem(itemId: Long) {
        show { list -> list.map { r -> r.copy(items = r.items.filter { it.id != itemId }) } }
        send { repository.removeItem(itemId) }
    }

    fun setDayStart(time: LocalTime) {
        val s = _state.value.settings ?: return
        if (time > LocalTime.NOON) return
        _state.update { it.copy(settings = s.copy(dayStartsAt = time)) }
        send(reload = true) { repository.updateSettings(s.copy(dayStartsAt = time)) }
    }

    fun useDeviceZone() {
        val s = _state.value.settings ?: return
        _state.update { it.copy(settings = s.copy(timeZone = deviceZone)) }
        send(reload = true) { repository.updateSettings(s.copy(timeZone = deviceZone)) }
    }

    fun signOut() {
        viewModelScope.launch { user.signOut() }
    }

    /**
     * Deletes the account and everything in it, confirmed with the password
     * (or the email, for an account that signs in with Google). Done, the
     * session ends and the app goes back to signing in.
     */
    fun deleteAccount(confirm: String, onRefused: (String) -> Unit) {
        val withPassword = me.value?.hasPassword ?: true
        viewModelScope.launch {
            when (val r = user.deleteAccount(confirm, withPassword)) {
                ChangeResult.Saved -> Unit
                is ChangeResult.Refused -> onRefused(r.message)
                else -> _state.update { it.copy(offline = true) }
            }
        }
    }

    companion object {
        /** createRoutine's answer when the server can't be reached. */
        const val OFFLINE = "offline"
    }
}
