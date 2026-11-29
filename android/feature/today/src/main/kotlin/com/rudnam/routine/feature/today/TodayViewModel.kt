package com.rudnam.routine.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.model.Today
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** Why something didn't happen, for the snackbar. */
sealed interface TodayProblem {
    data object Offline : TodayProblem

    data class Server(val message: String) : TodayProblem
}

data class TodayUiState(
    /** Today, as fetched (or kept from last time); null until there's anything. */
    val today: Today? = null,
    /** A past day being looked at, to tick what was forgotten; null for today. */
    val pastDay: Today? = null,
    /** The folded routine opened by hand, on today. */
    val opened: Long? = null,
    val loading: Boolean = true,
    val problem: TodayProblem? = null,
) {
    val shown: Today? get() = pastDay ?: today
    val isToday: Boolean get() = pastDay == null

    /** How far back a day can still be changed: 30 days, as the server allows. */
    val canGoBack: Boolean get() = shown?.let { s -> today == null || s.day > today.day.minusDays(30) } ?: false
}

@HiltViewModel
class TodayViewModel @Inject constructor(private val repository: RoutineRepository) : ViewModel() {
    private val local = MutableStateFlow(TodayUiState())

    val state: StateFlow<TodayUiState> = combine(repository.today, local) { today, s -> s.copy(today = today ?: s.today) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState(today = repository.today.value))

    init {
        refresh()
    }

    /** Fetches again: opening the app, coming back to it (the widget may have ticked things). */
    fun refresh() {
        viewModelScope.launch {
            val result = repository.refresh()
            local.update { it.copy(loading = false, problem = problemOf(result).takeIf { _ -> it.today == null && repository.today.value == null }) }
            local.value.pastDay?.let { load(it.day) }
            if (result is Fetched.Done) prefetch(result.value.day)
        }
    }

    private var prefetched = false

    /**
     * Once today is shown, fetches what the other tabs and the back arrow will want, once a
     * run, so opening them draws at once rather than behind a spinner. They refresh themselves.
     */
    private fun prefetch(today: LocalDate) {
        if (prefetched) return
        prefetched = true
        viewModelScope.launch {
            repository.history()
            repository.routines()
            repository.settings()
            repository.day(today.minusDays(1))
        }
    }

    fun open(routineId: Long?) = local.update { it.copy(opened = routineId) }

    fun previousDay() {
        val shown = state.value.shown ?: return
        load(shown.day.minusDays(1))
    }

    fun nextDay() {
        val s = state.value
        val shown = s.shown ?: return
        val next = shown.day.plusDays(1)
        if (s.today != null && next >= s.today.day) backToToday() else load(next)
    }

    fun backToToday() = local.update { it.copy(pastDay = null) }

    private fun load(day: LocalDate) {
        // A day fetched before shows at once, so the slide starts on the tap; it's fetched again below.
        repository.lastDay(day)?.let { known -> if (known.day != repository.today.value?.day) local.update { it.copy(pastDay = known) } }
        viewModelScope.launch {
            when (val r = repository.day(day)) {
                is Fetched.Done -> local.update { it.copy(pastDay = if (r.value.day == repository.today.value?.day) null else r.value) }
                else -> local.update { it.copy(problem = problemOf(r)) }
            }
        }
    }

    fun setDone(itemId: Long, done: Boolean) {
        val s = state.value
        val day = s.shown?.day ?: return
        s.pastDay?.let { past ->
            local.update { it.copy(pastDay = past.copy(routines = past.routines.map { r -> r.copy(items = r.items.map { i -> if (i.id == itemId) i.copy(done = done) else i }) })) }
        }
        viewModelScope.launch {
            val result = repository.setDone(day, itemId, done)
            if (result != ChangeResult.Saved) {
                local.update { it.copy(problem = problemOf(result)) }
                if (s.pastDay != null) load(day)
            }
        }
    }

    fun setOff(routineId: Long, off: Boolean) {
        val s = state.value
        val day = s.shown?.day ?: return
        s.pastDay?.let { past ->
            local.update { it.copy(pastDay = past.copy(routines = past.routines.map { r -> if (r.id == routineId) r.copy(off = off) else r })) }
        }
        viewModelScope.launch {
            val result = repository.setOff(day, routineId, off)
            if (result != ChangeResult.Saved) {
                local.update { it.copy(problem = problemOf(result)) }
                if (s.pastDay != null) load(day)
            }
        }
    }

    fun problemShown() = local.update { it.copy(problem = null) }

    private fun problemOf(result: Any): TodayProblem? = when (result) {
        is Fetched.Done<*>, ChangeResult.Saved -> null
        is Fetched.Failed -> TodayProblem.Server(result.message)
        is ChangeResult.Refused -> TodayProblem.Server(result.message)
        else -> TodayProblem.Offline
    }
}
