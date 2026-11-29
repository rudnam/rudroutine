package com.rudnam.routine.feature.today

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import com.rudnam.routine.core.designsystem.theme.RoutineMotion
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.designsystem.theme.figures
import com.rudnam.routine.core.model.DayItem
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.model.Today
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

/**
 * Today, in the "Sky" look (as the website's): the routine whose time it is in a panel the colour
 * of the sky at its start time, its items on a white sheet; the other routines folded into one list.
 * Motion only answers what was done: a tick pops, the meter fills, finishing raises the sun,
 * another day slides in the way it was asked for.
 */
@Composable
internal fun TodayScreen(state: TodayUiState, actions: TodayViewModel?, onMakeRoutine: () -> Unit, problem: String? = null) {
    val shown = state.shown
    when {
        shown == null && state.loading -> PageLoading(Modifier.fillMaxSize())
        shown == null -> ProblemMessage(problem ?: stringResource(R.string.feature_today_offline), Modifier.padding(24.dp), onRetry = { actions?.refresh() })
        else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            DayBar(shown.day, state.isToday, state.canGoBack, actions)
            AnimatedContent(
                targetState = shown,
                contentKey = { it.day },
                transitionSpec = {
                    // An earlier day comes in from the left; a later one from the right.
                    val later = targetState.day > initialState.day
                    (slideInHorizontally(RoutineMotion.pageSpring()) { w -> if (later) w / 10 else -w / 10 } + fadeIn(tween(200))) togetherWith
                        fadeOut(tween(90))
                },
                label = "day",
            ) { day -> DayList(day, state, actions, onMakeRoutine) }
        }
    }
}

@Composable
private fun DayList(shown: Today, state: TodayUiState, actions: TodayViewModel?, onMakeRoutine: () -> Unit) {
    val currentId = if (state.isToday) shown.current?.id else shown.routines.firstOrNull()?.id
    val current = shown.routines.firstOrNull { it.id == currentId }
    val others = shown.routines.filter { it.id != currentId }
    val opened = others.filter { !state.isToday || state.opened == it.id }
    val folded = others - opened.toSet()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = RoutineSpacing.Gutter, end = RoutineSpacing.Gutter, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (shown.routines.isEmpty()) {
            item {
                EmptyState(
                    text = stringResource(R.string.feature_today_empty),
                    title = stringResource(R.string.feature_today_empty_title),
                    action = { TextButton(onClick = onMakeRoutine) { Text(stringResource(R.string.feature_today_make_routine)) } },
                )
            }
        }
        current?.let { item(key = it.id) { SkyCard(it, main = true, isToday = state.isToday, actions = actions, modifier = Modifier.animateItem()) } }
        items(opened, key = { it.id }) { r ->
            SkyCard(
                r, main = false, isToday = state.isToday, actions = actions,
                onFold = if (state.isToday) ({ actions?.open(null) }) else null,
                modifier = Modifier.animateItem(),
            )
        }
        if (folded.isNotEmpty()) {
            item(key = "folded") {
                RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth().animateItem()) {
                    folded.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(color = RoutineTheme.colors.border)
                        Folded(r) { actions?.open(r.id) }
                    }
                }
            }
        }
    }
}

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val hhmm: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

@Composable
private fun DayBar(day: LocalDate, isToday: Boolean, canGoBack: Boolean, actions: TodayViewModel?) {
    val locale = LocalConfiguration.current.locales[0]
    val date = dayFormat.withLocale(locale).format(day)
    val colors = RoutineTheme.colors
    Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { actions?.previousDay() }, enabled = canGoBack) {
            LineIcon(RoutineIcons.back, contentDescription = stringResource(R.string.feature_today_previous_day), size = 20.dp)
        }
        Text(
            if (isToday) stringResource(R.string.feature_today_today_on, date) else date,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = colors.text,
        )
        if (!isToday) {
            TextButton(onClick = { actions?.backToToday() }) { Text(stringResource(R.string.feature_today_back_to_today)) }
        }
        IconButton(onClick = { actions?.nextDay() }, enabled = !isToday) {
            LineIcon(RoutineIcons.chevron, contentDescription = stringResource(R.string.feature_today_next_day), size = 20.dp)
        }
    }
}

/** A folded routine: its sky as a dot, its name, when it starts, how far along. A tap opens it. */
@Composable
private fun Folded(routine: DayRoutine, onOpen: () -> Unit) {
    val sky = Sky.at(routine.startsAt)
    val dark = RoutineTheme.colors.isDark
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(Brush.verticalGradient(if (dark) sky.dark else sky.light)))
        Text(routine.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(routine.startsAt.format(hhmm), color = RoutineTheme.colors.muted, style = MaterialTheme.typography.bodySmall.figures())
        Progress(routine, color = RoutineTheme.colors.muted)
    }
}

/** "3 / 5"; the number rolls up when it changes. */
@Composable
private fun Progress(routine: DayRoutine, color: Color) {
    if (routine.off) {
        Text(stringResource(R.string.feature_today_not_today), color = color, style = MaterialTheme.typography.bodySmall)
        return
    }
    val label = stringResource(R.string.feature_today_done_of, routine.doneCount, routine.items.size)
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = label }) {
        AnimatedContent(
            targetState = routine.doneCount,
            transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) },
            label = "count",
        ) { n -> Text("$n", color = color, style = MaterialTheme.typography.labelLarge.figures()) }
        Text(" / ${routine.items.size}", color = color, style = MaterialTheme.typography.labelLarge.figures())
    }
}

/** One segment per item (up to twelve; more share them), filling from the left as they're ticked. */
@Composable
private fun Meter(routine: DayRoutine, ink: Color, fillColor: Color, modifier: Modifier = Modifier) {
    val shown = minOf(routine.items.size, 12)
    if (shown == 0) return
    val filled = Math.round(routine.doneCount * shown / routine.items.size.toFloat())
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(shown) { i ->
            val fill by animateFloatAsState(if (i < filled) 1f else 0f, tween(350, easing = RoutineMotion.EmphasizedDecelerate), label = "segment")
            Canvas(Modifier.weight(1f).height(6.dp)) {
                val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                drawRoundRect(ink.copy(alpha = 0.18f), cornerRadius = r)
                if (fill > 0f) drawRoundRect(fillColor, size = Size(size.width * fill, size.height), cornerRadius = r)
            }
        }
    }
}

@Composable
private fun SkyCard(
    routine: DayRoutine,
    main: Boolean,
    isToday: Boolean,
    actions: TodayViewModel?,
    modifier: Modifier = Modifier,
    onFold: (() -> Unit)? = null,
) {
    val colors = RoutineTheme.colors
    val sky = Sky.at(routine.startsAt)
    val lightInk = sky.inkIsLight(colors.isDark)
    val ink = if (lightInk) Color(0xFFF1F2FB) else colors.text
    // What's done is terracotta; on a dark sky, its light shade so it shows.
    val meter = if (lightInk) Color(0xFFE8906A) else colors.done
    val label = if (colors.isDark) sky.labelDark else sky.label
    val finished = routine.finished
    // When the last item is ticked, the sky warms and the sun (or moon) rises. Animated only on
    // a change: a routine already done when the page opens starts risen.
    val rise by animateFloatAsState(if (finished) 1f else 0f, tween(1400, easing = RoutineMotion.EmphasizedDecelerate), label = "sunrise")
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(if (colors.isDark) sky.dark else sky.light)),
    ) {
        // The warm light of a finished routine.
        Box(Modifier.matchParentSize().alpha(0.55f * rise).background(Brush.verticalGradient(0f to sky.glow, 0.7f to Color.Transparent)))
        // Clear of the fold button, when there is one.
        Sun(sky, rise, Modifier.align(Alignment.TopEnd).offset(x = if (onFold != null) (-48).dp else 0.dp))
        CompositionLocalProvider(LocalContentColor provides ink) {
            Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 18.dp)) {
                    Text(
                        stringResource(R.string.feature_today_from, routine.startsAt.format(hhmm)),
                        color = label,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            routine.name,
                            Modifier.weight(1f).padding(end = if (onFold == null) 64.dp else 0.dp).semantics { heading() },
                            color = ink,
                            style = if (main) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineMedium,
                        )
                        onFold?.let {
                            IconButton(onClick = it) {
                                LineIcon(RoutineIcons.expand, contentDescription = stringResource(R.string.feature_today_fold), size = 20.dp, modifier = Modifier.scale(1f, -1f))
                            }
                        }
                    }
                    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!routine.off) Meter(routine, ink, meter, Modifier.width(220.dp).padding(end = 10.dp))
                        Progress(routine, color = ink)
                    }
                }
                Sheet(routine, isToday, actions)
            }
        }
    }
}

/** The sun, a soft disc, at the height its sky gives it; at night a crescent moon. [rise] lifts it. */
@Composable
private fun Sun(sky: Sky, rise: Float, modifier: Modifier = Modifier) {
    val top by animateDpAsState(sky.sunTop - 26.dp * rise, label = "sun")
    Canvas(modifier.offset(x = (-30).dp, y = top).size(64.dp).scale(1f + 0.2f * rise)) {
        val c = Offset(size.width / 2, size.height / 2)
        if (sky == Sky.NIGHT) {
            val r = size.minDimension * 0.27f
            val moon = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
            val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c + Offset(r * 0.55f, -r * 0.3f), r * 0.85f)) }
            drawPath(Path.combine(PathOperation.Difference, moon, bite), sky.sun)
        } else {
            drawCircle(Brush.radialGradient(0f to sky.sun, 0.42f to sky.sun, 0.7f to sky.sun.copy(alpha = 0f), center = c, radius = size.minDimension / 2), radius = size.minDimension / 2, center = c)
        }
    }
}

/** The white sheet in the sky: the items, and "Not today" or the "done" line. */
@Composable
private fun Sheet(routine: DayRoutine, isToday: Boolean, actions: TodayViewModel?) {
    val colors = RoutineTheme.colors
    CompositionLocalProvider(LocalContentColor provides colors.text) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surface).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
        ) {
            if (routine.off) {
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (isToday) R.string.feature_today_set_aside_today else R.string.feature_today_set_aside_day),
                        Modifier.weight(1f),
                        color = colors.muted,
                    )
                    TextButton(onClick = { actions?.setOff(routine.id, false) }) { Text(stringResource(R.string.feature_today_undo)) }
                }
                return@Column
            }
            routine.items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider(color = colors.border)
                ItemRow(item) { done -> actions?.setDone(item.id, done) }
            }
            AnimatedVisibility(visible = routine.finished, enter = expandVertically() + fadeIn(tween(300, delayMillis = 150))) {
                Text(
                    stringResource(R.string.feature_today_finished, routine.name),
                    Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.doneSoft.copy(alpha = 0.45f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = colors.text,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (!routine.finished) {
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

/** One item: the whole row is the tap target; a tap ticks it (the circle fills, the check pops in), another takes it back. */
@Composable
private fun ItemRow(item: DayItem, onChange: (Boolean) -> Unit) {
    val colors = RoutineTheme.colors
    val haptics = rememberHaptics()
    val fill by animateColorAsState(if (item.done) colors.done else colors.surface, tween(180), label = "tick")
    val check by animateFloatAsState(
        if (item.done) 1f else 0f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "check",
    )
    val text by animateColorAsState(if (item.done) colors.muted else colors.text, tween(250), label = "name")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = item.done, role = Role.Checkbox) {
                if (it) haptics.success()
                onChange(it)
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(fill).border(2.dp, if (item.done) colors.done else colors.border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (check > 0.01f) {
                LineIcon(RoutineIcons.check, contentDescription = null, tint = colors.surface, size = 18.dp, stroke = 2.4f, modifier = Modifier.scale(check).alpha(check.coerceIn(0f, 1f)))
            }
        }
        Text(item.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = text)
    }
}
