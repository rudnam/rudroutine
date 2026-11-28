package com.rudnam.routine.feature.today

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rudnam.routine.core.designsystem.component.EmptyState
import com.rudnam.routine.core.designsystem.component.PageLoading
import com.rudnam.routine.core.designsystem.component.ProblemMessage
import com.rudnam.routine.core.designsystem.component.RoutinePanel
import com.rudnam.routine.core.designsystem.component.rememberHaptics
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.designsystem.theme.figures
import com.rudnam.routine.core.model.DayItem
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.ui.serverText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun TodayDestination(snackbar: SnackbarHostState, onMakeRoutine: () -> Unit, viewModel: TodayViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Back to the app: the day or the routine may have moved on, and the widget may have ticked things.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    val offline = stringResource(R.string.feature_today_offline)
    val problem = state.problem
    val problemText = when (problem) {
        TodayProblem.Offline -> offline
        is TodayProblem.Server -> problem.message.ifEmpty { null }?.let { serverText(it) } ?: offline
        null -> null
    }
    LaunchedEffect(problemText) {
        if (problemText != null && state.shown != null) {
            viewModel.problemShown()
            snackbar.showSnackbar(problemText)
        }
    }
    TodayScreen(state, viewModel, onMakeRoutine, problemText.takeIf { state.shown == null })
}

@Composable
internal fun TodayScreen(state: TodayUiState, actions: TodayViewModel?, onMakeRoutine: () -> Unit, problem: String? = null) {
    val shown = state.shown
    when {
        shown == null && state.loading -> PageLoading(Modifier.fillMaxSize())
        shown == null -> ProblemMessage(problem ?: stringResource(R.string.feature_today_offline), Modifier.padding(24.dp), onRetry = { actions?.refresh() })
        else -> {
            val currentId = if (state.isToday) shown.current?.id else shown.routines.firstOrNull()?.id
            val current = shown.routines.firstOrNull { it.id == currentId }
            val others = shown.routines.filter { it.id != currentId }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item { DayBar(shown.day, state.isToday, state.canGoBack, actions) }
                if (shown.routines.isEmpty()) {
                    item {
                        EmptyState(
                            text = stringResource(R.string.feature_today_empty),
                            title = stringResource(R.string.feature_today_empty_title),
                            action = { TextButton(onClick = onMakeRoutine) { Text(stringResource(R.string.feature_today_make_routine)) } },
                        )
                    }
                }
                current?.let { item(key = it.id) { RoutineCard(it, main = true, isToday = state.isToday, actions = actions) } }
                items(others, key = { it.id }) { r ->
                    if (!state.isToday || state.opened == r.id) {
                        RoutineCard(r, main = false, isToday = state.isToday, actions = actions, onFold = if (state.isToday) ({ actions?.open(null) }) else null)
                    } else {
                        Folded(r) { actions?.open(r.id) }
                    }
                }
            }
        }
    }
}

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
private fun DayBar(day: LocalDate, isToday: Boolean, canGoBack: Boolean, actions: TodayViewModel?) {
    val locale = LocalConfiguration.current.locales[0]
    val date = dayFormat.withLocale(locale).format(day)
    Row(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { actions?.previousDay() }, enabled = canGoBack) {
            LineIcon(RoutineIcons.back, contentDescription = stringResource(R.string.feature_today_previous_day), size = 20.dp)
        }
        Text(
            if (isToday) stringResource(R.string.feature_today_today_on, date) else date,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
        )
        if (!isToday) {
            TextButton(onClick = { actions?.backToToday() }) { Text(stringResource(R.string.feature_today_back_to_today)) }
        }
    }
}

@Composable
private fun Folded(routine: DayRoutine, onOpen: () -> Unit) {
    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth(), onClick = onOpen) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(routine.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Progress(routine)
        }
    }
}

@Composable
private fun Progress(routine: DayRoutine) {
    val colors = RoutineTheme.colors
    if (routine.off) {
        Text(stringResource(R.string.feature_today_not_today), color = colors.muted, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val label = stringResource(R.string.feature_today_done_of, routine.doneCount, routine.items.size)
    Text(
        "${routine.doneCount} / ${routine.items.size}",
        Modifier.semantics { contentDescription = label },
        color = if (routine.finished) colors.done else colors.muted,
        style = MaterialTheme.typography.bodyMedium.figures(),
    )
}

@Composable
private fun RoutineCard(routine: DayRoutine, main: Boolean, isToday: Boolean, actions: TodayViewModel?, onFold: (() -> Unit)? = null) {
    val colors = RoutineTheme.colors
    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = if (main) 18.dp else 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    routine.name,
                    Modifier.weight(1f).semantics { heading() },
                    style = if (main) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                )
                Progress(routine)
                onFold?.let {
                    IconButton(onClick = it) { LineIcon(RoutineIcons.expand, contentDescription = stringResource(R.string.feature_today_fold), size = 20.dp, modifier = Modifier) }
                }
            }
            Spacer(Modifier.size(4.dp))
            if (routine.off) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (isToday) R.string.feature_today_set_aside_today else R.string.feature_today_set_aside_day),
                        Modifier.weight(1f),
                        color = colors.muted,
                    )
                    TextButton(onClick = { actions?.setOff(routine.id, false) }) { Text(stringResource(R.string.feature_today_undo)) }
                }
            } else {
                routine.items.forEachIndexed { i, item ->
                    if (i > 0) HorizontalDivider(color = colors.border)
                    ItemRow(item) { done -> actions?.setDone(item.id, done) }
                }
                if (routine.finished) {
                    Text(
                        stringResource(R.string.feature_today_finished, routine.name),
                        Modifier.padding(top = 8.dp),
                        color = colors.done,
                        style = MaterialTheme.typography.labelLarge,
                    )
                } else {
                    TextButton(onClick = { actions?.setOff(routine.id, true) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                        Text(
                            stringResource(if (isToday) R.string.feature_today_not_today else R.string.feature_today_not_this_day),
                            color = colors.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

/** One item: the whole row is the tap target; a tap ticks it, another takes it back. */
@Composable
private fun ItemRow(item: DayItem, onChange: (Boolean) -> Unit) {
    val colors = RoutineTheme.colors
    val haptics = rememberHaptics()
    val fill by animateColorAsState(if (item.done) colors.done else colors.surface, label = "tick")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = item.done, role = Role.Checkbox) {
                if (it) haptics.success()
                onChange(it)
            }
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(fill).border(2.dp, if (item.done) colors.done else colors.border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (item.done) LineIcon(RoutineIcons.check, contentDescription = null, tint = colors.onAction, size = 18.dp, stroke = 2.4f)
        }
        Text(
            item.name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (item.done) colors.muted else colors.text,
            textDecoration = if (item.done) TextDecoration.LineThrough else null,
        )
    }
}
