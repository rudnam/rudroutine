package com.rudnam.routine.feature.history

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.designsystem.component.PageLoading
import com.rudnam.routine.core.designsystem.component.ProblemMessage
import com.rudnam.routine.core.designsystem.component.RoutinePanel
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.DayResult
import com.rudnam.routine.core.model.History
import com.rudnam.routine.core.model.RoutineHistory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import javax.inject.Inject

const val WEEKS = 5

sealed interface HistoryUiState {
    data object Loading : HistoryUiState

    data object Problem : HistoryUiState

    data class Ready(val history: History) : HistoryUiState
}

@HiltViewModel
class HistoryViewModel @Inject constructor(private val repository: RoutineRepository) : ViewModel() {
    // What was fetched before (or ahead, by Today) shows at once; load() refreshes it.
    private val _state = MutableStateFlow<HistoryUiState>(repository.lastHistory?.let { HistoryUiState.Ready(it) } ?: HistoryUiState.Loading)
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    fun load() {
        viewModelScope.launch {
            when (val r = repository.history(WEEKS * 7)) {
                is Fetched.Done -> _state.value = HistoryUiState.Ready(r.value)
                else -> if (_state.value !is HistoryUiState.Ready) _state.value = HistoryUiState.Problem
            }
        }
    }
}

@Composable
fun HistoryDestination(viewModel: HistoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.load() }
    HistoryScreen(state, onRetry = viewModel::load)
}

@Composable
internal fun HistoryScreen(state: HistoryUiState, onRetry: () -> Unit = {}) {
    when (state) {
        HistoryUiState.Loading -> PageLoading(Modifier.fillMaxSize())
        HistoryUiState.Problem -> ProblemMessage(stringResource(R.string.feature_history_offline), Modifier.padding(24.dp), onRetry)
        is HistoryUiState.Ready -> LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(RoutineSpacing.Gutter),
            verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.history.routines.isEmpty()) {
                item { Text(stringResource(R.string.feature_history_empty), color = RoutineTheme.colors.muted) }
            }
            items(state.history.routines, key = { it.id }) { RoutineCard(it, state.history.to) }
        }
    }
}

@Composable
private fun RoutineCard(routine: RoutineHistory, today: LocalDate) {
    val colors = RoutineTheme.colors
    val past = routine.days.filter { it.day < today && !it.off && it.total > 0 }
    val kept = past.count { it.all }
    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Column(Modifier.padding(RoutineSpacing.Panel), verticalArrangement = Arrangement.spacedBy(RoutineSpacing.InPanel)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(routine.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (past.isNotEmpty()) {
                    Text(stringResource(R.string.feature_history_kept, kept, past.size), color = colors.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Calendar(routine.days, today)
            Legend(rest = routine.days.any { it.rest })
            if (routine.mostMissed.isNotEmpty()) {
                Text(stringResource(R.string.feature_history_missed_most), style = MaterialTheme.typography.titleSmall)
                Column {
                    routine.mostMissed.forEach { m ->
                        HorizontalDivider(color = colors.border)
                        Row(Modifier.padding(vertical = 8.dp)) {
                            Text(m.name, Modifier.weight(1f))
                            Text(stringResource(R.string.feature_history_missed_of, m.missed, m.of), color = colors.muted)
                        }
                    }
                }
            }
        }
    }
}

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** Five weeks, Monday to Sunday, ending with the week of today. */
@Composable
private fun Calendar(days: List<DayResult>, today: LocalDate) {
    val colors = RoutineTheme.colors
    val locale = LocalConfiguration.current.locales[0]
    val byDay = days.associateBy { it.day }
    val lastSunday = today.plusDays((7 - today.dayOfWeek.value).toLong())
    val first = lastSunday.minusDays(WEEKS * 7L - 1)
    val doneOf = stringResource(R.string.feature_history_done_of)
    val notToday = stringResource(R.string.feature_history_not_today)
    val restDay = stringResource(R.string.feature_history_rest)
    Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DayOfWeek.entries.forEach {
                Text(
                    it.getDisplayName(TextStyle.NARROW, locale),
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                )
            }
        }
        for (week in 0 until WEEKS) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 0 until 7) {
                    val day = first.plusDays(week * 7L + d)
                    val r = byDay[day]
                    val future = day > today
                    val (fill, kind) = when {
                        future -> Color.Transparent to null
                        r == null -> colors.sunken.copy(alpha = 0.45f) to null
                        // Not a day it's on: an empty outline, as a day to come.
                        r.rest -> Color.Transparent to restDay
                        r.off -> colors.border to notToday
                        r.total == 0 -> colors.sunken to null
                        r.all -> colors.done to doneOf.format(r.done, r.total)
                        r.done > 0 -> colors.doneSoft to doneOf.format(r.done, r.total)
                        else -> colors.sunken to doneOf.format(r.done, r.total)
                    }
                    val label = dayFormat.withLocale(locale).format(day) + (kind?.let { ": $it" } ?: "")
                    var cell = Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(fill)
                    if (future || (r != null && (r.rest || !r.off) && r.done == 0)) cell = cell.border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    if (day == today) cell = cell.border(2.dp, colors.text, RoundedCornerShape(6.dp))
                    Box(cell.semantics { contentDescription = label })
                }
            }
        }
    }
}

/** What the cells mean; with [rest], also the days of the week the routine isn't on (as on the website). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(rest: Boolean) {
    val colors = RoutineTheme.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOfNotNull(
            colors.done to R.string.feature_history_all,
            colors.doneSoft to R.string.feature_history_some,
            colors.sunken to R.string.feature_history_none,
            colors.border to R.string.feature_history_not_today,
            (Color.Transparent to R.string.feature_history_rest_legend).takeIf { rest },
        ).forEach { (c, label) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                var swatch = Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(c)
                if (c == Color.Transparent) swatch = swatch.border(1.dp, colors.border, RoundedCornerShape(3.dp))
                Box(swatch)
                Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
        }
    }
}
