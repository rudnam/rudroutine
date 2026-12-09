package com.rudnam.routine.feature.history

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineMotion
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.Habit
import com.rudnam.routine.core.model.HabitDay
import com.rudnam.routine.core.model.HabitHistory
import com.rudnam.routine.core.model.HabitRoutine
import com.rudnam.routine.core.model.Habits
import com.rudnam.routine.core.model.PastHabit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject

// History: each habit (an item, followed if it moved to another routine) as
// a line of its last 30 days, and the habits taken out, folded away at the
// end, as on the website. Two marks only: done, and not done. A day nothing
// was expected is empty, and past days show as they were. No streaks, and no
// score for what was dropped.

/** The last 30 days, on any screen. */
const val DAYS = 30

sealed interface HistoryUiState {
    data object Loading : HistoryUiState

    data object Problem : HistoryUiState

    data class Ready(val history: Habits) : HistoryUiState
}

/** A habit's whole history, opened from History. */
sealed interface HabitUiState {
    data object Loading : HabitUiState

    data object Problem : HabitUiState

    data class Ready(val habit: HabitHistory) : HabitUiState
}

@HiltViewModel
class HistoryViewModel @Inject constructor(private val repository: RoutineRepository) : ViewModel() {
    // What was fetched before (or ahead, by Today) shows at once; load() refreshes it.
    private val _state = MutableStateFlow<HistoryUiState>(repository.lastHistory?.let { HistoryUiState.Ready(it) } ?: HistoryUiState.Loading)
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    fun load() {
        viewModelScope.launch {
            when (val r = repository.history(DAYS)) {
                is Fetched.Done -> _state.value = HistoryUiState.Ready(r.value)
                else -> if (_state.value !is HistoryUiState.Ready) _state.value = HistoryUiState.Problem
            }
        }
    }

    // The habit opened, if any: its item's id, and its history.
    private val _habit = MutableStateFlow<Pair<Long, HabitUiState>?>(null)
    val habit: StateFlow<Pair<Long, HabitUiState>?> = _habit.asStateFlow()

    fun open(id: Long) {
        _habit.value = id to HabitUiState.Loading
        viewModelScope.launch {
            val r = repository.habit(id)
            if (_habit.value?.first != id) return@launch
            _habit.value = id to if (r is Fetched.Done) HabitUiState.Ready(r.value) else HabitUiState.Problem
        }
    }

    fun close() {
        _habit.value = null
    }
}

@Composable
fun HistoryDestination(viewModel: HistoryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val habit by viewModel.habit.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.load() }
    // Kept out here, so coming back from a habit lands where the list was.
    val list = rememberLazyListState()
    if (habit != null) BackHandler(onBack = viewModel::close)
    // A habit is a level down: it slides in forward, and back out, as the website's does.
    AnimatedContent(habit, contentKey = { it?.first }, transitionSpec = { level(if (targetState != null) 1 else -1) }, label = "habit") { open ->
        if (open != null) {
            HabitScreen(open.second, onBack = viewModel::close, onRetry = { viewModel.open(open.first) })
        } else {
            HistoryScreen(state, onRetry = viewModel::load, onOpen = viewModel::open, list = list)
        }
    }
}

/*
 * Into a habit (1) or back out (-1), as the tabs move: the old page fades out at once while
 * the new one slides in a little from the side it comes from, quick to start and gentle to land.
 */
private const val LEVEL_IN = 240
private const val LEVEL_IN_DELAY = 30
private const val LEVEL_OUT = 90

private fun level(direction: Int): ContentTransform =
    (
        fadeIn(tween(LEVEL_IN - LEVEL_IN_DELAY, delayMillis = LEVEL_IN_DELAY, easing = RoutineMotion.EmphasizedDecelerate)) +
            slideInHorizontally(tween(LEVEL_IN, easing = RoutineMotion.EmphasizedDecelerate)) { w -> direction * w / 16 }
        ) togetherWith (
        fadeOut(tween(LEVEL_OUT, easing = LinearEasing)) +
            slideOutHorizontally(tween(LEVEL_OUT, easing = LinearEasing)) { w -> -direction * w / 32 }
        )

@Composable
internal fun HistoryScreen(state: HistoryUiState, onRetry: () -> Unit = {}, pastOpenAtFirst: Boolean = false, onOpen: (Long) -> Unit = {}, list: LazyListState = rememberLazyListState()) {
    var pastOpen by rememberSaveable { mutableStateOf(pastOpenAtFirst) }
    when (state) {
        HistoryUiState.Loading -> PageLoading(Modifier.fillMaxSize())
        HistoryUiState.Problem -> ProblemMessage(stringResource(R.string.feature_history_offline), Modifier.padding(24.dp), onRetry)
        is HistoryUiState.Ready -> {
            val h = state.history
            val length = DAYS
            // The last 30 days, today at the right; days before there was any history are blank.
            val first = h.to.minusDays(length - 1L)
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(RoutineSpacing.Gutter),
                verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (h.routines.isEmpty() && h.past.isEmpty()) {
                    item { Text(stringResource(R.string.feature_history_empty), color = RoutineTheme.colors.muted) }
                }
                items(h.routines, key = { it.id }) { RoutineCard(it, h.from, first, length, onOpen) }
                if (h.past.isNotEmpty()) {
                    item(key = "past") { PastHabits(h.past, pastOpen) { pastOpen = !pastOpen } }
                }
            }
        }
    }
}

@Composable
private fun RoutineCard(routine: HabitRoutine, from: LocalDate, first: LocalDate, length: Int, onOpen: (Long) -> Unit) {
    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        // A habit's line is a touch target that reaches past its text (8dp across, 6dp up and down):
        // the panel's edge less that, so the text lines up as before.
        Column(Modifier.padding(horizontal = RoutineSpacing.Panel - 8.dp, vertical = RoutineSpacing.Panel - 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(routine.name, Modifier.semantics { heading() }.padding(start = 8.dp, top = 6.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge)
            routine.habits.forEach { HabitLine(it, from, first, length) { onOpen(it.id) } }
        }
    }
}

/** A habit: its name, how many days it was done of those it counted, and a row of dots from [first]. */
@Composable
private fun HabitLine(habit: Habit, from: LocalDate, first: LocalDate, length: Int, onOpen: () -> Unit) {
    val colors = RoutineTheme.colors
    // Days after today have nothing, and show as nothing.
    val shown = (0 until length).map { habit.days.getOrNull(ChronoUnit.DAYS.between(from, first.plusDays(it.toLong())).toInt()) ?: HabitDay.None }
    // Counted over the days shown, as the server counts: done, of done or missed.
    val done = shown.count { it == HabitDay.Done }
    val of = done + shown.count { it == HabitDay.Missed }
    val said = stringResource(R.string.feature_history_habit, habit.name, done, of)
    // Tapping it opens its whole history.
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .clearAndSetSemantics {
                contentDescription = said
                role = Role.Button
                onClick { onOpen(); true }
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(habit.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (of > 0) {
                Text(
                    stringResource(R.string.feature_history_done_of, done, of),
                    color = colors.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        // One row of days, evenly spaced across the card.
        val narrow = LocalConfiguration.current.screenWidthDp < 400
        val size = if (narrow) 7.dp else 8.dp
        // Today, the last, a bit bigger: what's still open today shows at a glance.
        val todaySize = if (narrow) 11.dp else 12.dp
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            shown.forEachIndexed { i, state ->
                var dot = Modifier.size(if (i == shown.lastIndex) todaySize else size).clip(CircleShape)
                // Today not done yet looks like a day not done: it isn't counted until it's done.
                when (state) {
                    HabitDay.Done -> dot = dot.background(colors.done)
                    HabitDay.Missed, HabitDay.Today -> dot = dot.background(colors.sunken)
                    HabitDay.None -> {}
                }
                Box(dot)
            }
        }
    }
}

/** The habits taken out: folded until asked for; when, and for how long, and no score. */
@Composable
private fun PastHabits(past: List<PastHabit>, open: Boolean, onToggle: () -> Unit) {
    val colors = RoutineTheme.colors
    val locale = LocalConfiguration.current.locales[0]
    val format = DateTimeFormatter.ofPattern(if (locale.language == "ja") "M月d日" else "MMM d", locale)
    val shown = stringResource(if (open) R.string.feature_history_expanded else R.string.feature_history_collapsed)
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).semantics { stateDescription = shown }.padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.feature_history_past), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(past.size.toString(), color = colors.muted)
            LineIcon(RoutineIcons.expand, contentDescription = null, size = 20.dp, tint = colors.muted, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 6.dp)) {
                past.forEach { p ->
                    HorizontalDivider(color = colors.border)
                    Column(Modifier.padding(vertical = 11.dp)) {
                        Text(p.name)
                        val span = if (p.from == p.to) format.format(p.from) else "${format.format(p.from)} – ${format.format(p.to)}"
                        Text(
                            listOf(p.routine, span, duration(p.days)).filter { it.isNotEmpty() }.joinToString(" · "),
                            color = colors.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

/** How long a habit lasted: days, then weeks, then months. */
@Composable
private fun duration(days: Int): String = when {
    days < 14 -> pluralStringResource(R.plurals.feature_history_days, days, days)
    days < 60 -> ((days + 3) / 7).let { pluralStringResource(R.plurals.feature_history_weeks, it, it) }
    else -> ((days + 15) / 30).let { pluralStringResource(R.plurals.feature_history_months, it, it) }
}
