package com.rudnam.routine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rudnam.routine.core.data.repository.UserRepository
import com.rudnam.routine.core.datastore.Appearance
import com.rudnam.routine.core.datastore.SessionStore
import com.rudnam.routine.core.datastore.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the app as a whole shows: who's signed in, and how it looks. */
@HiltViewModel
class MainActivityViewModel @Inject constructor(
    session: SessionStore,
    preferences: UserPreferencesRepository,
    user: UserRepository,
) : ViewModel() {
    val uiState: StateFlow<MainUiState> = combine(session.token, preferences.preferences) { token, prefs ->
        MainUiState.Ready(signedIn = token != null, appearance = prefs.appearance)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MainUiState.Loading)

    init {
        // Signed in: who it is, for the account section.
        viewModelScope.launch {
            session.token.map { it != null }.distinctUntilChanged().filter { it }.collect { user.refreshMe() }
        }
    }
}

sealed interface MainUiState {
    data object Loading : MainUiState

    data class Ready(val signedIn: Boolean, val appearance: Appearance) : MainUiState
}
