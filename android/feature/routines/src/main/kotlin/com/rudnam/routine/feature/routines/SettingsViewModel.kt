package com.rudnam.routine.feature.routines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.data.repository.UserRepository
import com.rudnam.routine.core.datastore.Appearance
import com.rudnam.routine.core.datastore.UserPreferencesRepository
import com.rudnam.routine.core.model.Connection
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.Me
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

data class SettingsUiState(
    val settings: DaySettings? = null,
    /** Apps connected over MCP; null until fetched. */
    val connections: List<Connection>? = null,
    /** The last change the server refused or couldn't get: why, for the snackbar. */
    val message: String? = null,
    val offline: Boolean = false,
)

/** Settings: the look, when a day starts and in which time zone, and the account. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: RoutineRepository,
    private val user: UserRepository,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState(settings = repository.lastSettings))
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    val me: StateFlow<Me?> = user.me.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Light, dark, or the phone's: kept on the phone. */
    val appearance: StateFlow<Appearance> =
        preferences.preferences.map { it.appearance }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Appearance.System)

    /** The phone's own time zone, which days can follow. */
    val deviceZone: String = ZoneId.systemDefault().id

    /** The website's Settings page, where Claude is connected. */
    val websiteSettings: String get() = user.websiteSettings

    fun load() {
        viewModelScope.launch {
            val settings = repository.settings()
            _state.update { it.copy(settings = (settings as? Fetched.Done)?.value ?: it.settings) }
        }
        viewModelScope.launch {
            val connections = user.connections()
            _state.update { it.copy(connections = (connections as? Fetched.Done)?.value ?: it.connections) }
        }
    }

    /** Disconnects an app: it can no longer reach the routines. */
    fun disconnect(connection: Connection) {
        _state.update { s -> s.copy(connections = s.connections?.filter { it.id != connection.id }) }
        viewModelScope.launch {
            when (val r = user.disconnect(connection.id)) {
                ChangeResult.Saved -> Unit
                is ChangeResult.Refused -> _state.update { it.copy(message = r.message) }
                else -> _state.update { it.copy(offline = true) }
            }
            load()
        }
    }

    fun messageShown() = _state.update { it.copy(message = null, offline = false) }

    fun setAppearance(appearance: Appearance) {
        viewModelScope.launch { preferences.setAppearance(appearance) }
    }

    private fun save(next: DaySettings) {
        _state.update { it.copy(settings = next) }
        viewModelScope.launch {
            when (val r = repository.updateSettings(next)) {
                ChangeResult.Saved -> load()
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

    fun setDayStart(time: LocalTime) {
        val s = _state.value.settings ?: return
        if (time > LocalTime.NOON) return
        save(s.copy(dayStartsAt = time))
    }

    fun useDeviceZone() {
        val s = _state.value.settings ?: return
        save(s.copy(timeZone = deviceZone))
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
}
