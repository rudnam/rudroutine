package com.rudnam.routine.feature.routines

import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rudnam.routine.core.designsystem.component.RoutinePanel
import com.rudnam.routine.core.designsystem.component.rememberHaptics
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.EveryDay
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

internal val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** A panel with a title: one section of a page. */
@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Column(Modifier.padding(RoutineSpacing.Panel), verticalArrangement = Arrangement.spacedBy(RoutineSpacing.InPanel)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
internal fun TimeRow(label: String, time: LocalTime, onPick: (LocalTime) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TimeButton(time, onPick)
    }
}

/** A time, HH:MM, in a pill with a clock (so it reads as something to tap); a tap opens the clock to change it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeButton(time: LocalTime, onPick: (LocalTime) -> Unit) {
    val colors = RoutineTheme.colors
    var picking by rememberSaveable { mutableStateOf(false) }
    Surface(onClick = { picking = true }, shape = RoundedCornerShape(12.dp), color = colors.sunken) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(clock.format(time), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(8.dp))
            LineIcon(RoutineIcons.clock, contentDescription = null, size = 16.dp, tint = colors.muted)
        }
    }
    if (picking) {
        val picker = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = false },
            text = { TimePicker(picker) },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    onPick(LocalTime.of(picker.hour, picker.minute))
                }) { Text(stringResource(R.string.feature_routines_save)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.feature_routines_cancel)) } },
        )
    }
}

/**
 * A name edited in place: Done, or leaving the field, saves it (a blank one
 * goes back to what it was). [field] draws the text field from the value,
 * its change handler, and the modifier that notices leaving it.
 */
@Composable
internal fun NameField(
    name: String,
    onRename: (String) -> Unit,
    field: @Composable (value: String, onValue: (String) -> Unit, modifier: Modifier) -> Unit,
) {
    var value by remember(name) { mutableStateOf(name) }
    var focused by remember { mutableStateOf(false) }
    val save by rememberUpdatedState {
        val v = value.trim()
        if (v.isNotEmpty() && v != name) onRename(v) else value = name
    }
    field(value, { value = it.take(60) }, Modifier.onFocusChanged { f ->
        if (focused && !f.isFocused) save()
        focused = f.isFocused
    })
}

/**
 * An item's name in the editor's list, edited in place as on the website:
 * tap it and type; the keyboard's Done (or tapping elsewhere) saves.
 * Underlined while it's being edited.
 */
@Composable
internal fun InlineName(name: String, label: String, onRename: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = RoutineTheme.colors
    val focus = LocalFocusManager.current
    NameField(name, onRename) { value, onValue, noticeLeaving ->
        var editing by remember { mutableStateOf(false) }
        BasicTextField(
            value = value,
            onValueChange = onValue,
            modifier = modifier
                .then(noticeLeaving)
                .onFocusChanged { editing = it.isFocused }
                .semantics { contentDescription = label }
                .drawBehind {
                    if (editing) drawLine(colors.done, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), 2.dp.toPx())
                }
                .padding(vertical = 12.dp),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.text),
            cursorBrush = SolidColor(colors.done),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
    }
}

@Composable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

/** "Every day", "Weekdays", "Weekends", or the days, Sunday first: "Sun, Wed, Fri". */
@Composable
internal fun daysSummary(days: Set<Int>): String {
    val locale = locale()
    return when (days) {
        EveryDay -> stringResource(R.string.feature_routines_every_day)
        (1..5).toSet() -> stringResource(R.string.feature_routines_weekdays)
        setOf(6, 7) -> stringResource(R.string.feature_routines_weekends)
        else -> days.sortedBy { it % 7 }.joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
    }
}

/** Seven round toggles, Sunday first, for the days of the week a routine is on. The last day on can't be turned off. */
@Composable
internal fun WeekdayPicker(days: Set<Int>, onChange: (Set<Int>) -> Unit) {
    val colors = RoutineTheme.colors
    val locale = locale()
    Row(Modifier.fillMaxWidth().widthIn(max = 360.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // The week starts on Sunday.
        for (d in listOf(7, 1, 2, 3, 4, 5, 6)) {
            val on = d in days
            val day = DayOfWeek.of(d)
            Box(
                Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .clip(CircleShape)
                    .background(if (on) colors.done.copy(alpha = 0.16f) else Color.Transparent)
                    .border(1.5.dp, if (on) colors.done else colors.border, CircleShape)
                    .toggleable(value = on, role = Role.Checkbox) { turnOn ->
                        if (turnOn) onChange(days + d) else if (days.size > 1) onChange(days - d)
                    }
                    .semantics { contentDescription = day.getDisplayName(TextStyle.FULL, locale) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    day.getDisplayName(TextStyle.SHORT, locale).take(2),
                    color = if (on) colors.done else colors.muted,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/**
 * The list a [ReorderableColumn] is in, so dragging a row near its top or
 * bottom scrolls it. [viewport] is the list's bounds in the window.
 */
@Stable
class AutoScroll(val list: LazyListState) {
    var viewport by mutableStateOf<Rect?>(null)
}

/** Keeps [autoScroll]'s viewport up to date: on the list itself. */
internal fun Modifier.autoScrollViewport(autoScroll: AutoScroll): Modifier = onGloballyPositioned { autoScroll.viewport = it.boundsInWindow() }

/**
 * Rows dragged by their handles into another order: held a moment, the row
 * lifts and follows the finger and the others make room; letting go calls [onMove] once. Near the
 * top or bottom of [autoScroll]'s list, the list scrolls. TalkBack gets
 * "Move up" and "Move down" actions on each handle instead.
 *
 * [row] draws one row, given the modifier for its handle.
 */
@Composable
internal fun <T> ReorderableColumn(
    items: List<T>,
    keyOf: (T) -> Any,
    onMove: (Int, Int) -> Unit,
    handleLabel: @Composable (T) -> String,
    moveUpLabel: @Composable (T) -> String,
    moveDownLabel: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    autoScroll: AutoScroll? = null,
    row: @Composable (item: T, handle: Modifier) -> Unit,
) {
    val colors = RoutineTheme.colors
    val haptics = rememberHaptics()
    val current by rememberUpdatedState(items)
    val move by rememberUpdatedState(onMove)
    var dragged by remember { mutableStateOf<Any?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(0) }
    // -1 near the list's top, 1 near its bottom, 0 elsewhere.
    var edge by remember { mutableIntStateOf(0) }

    /** Where the dragged row would go if let go now: rows are one height apart. */
    fun target(list: List<T>): Pair<Int, Int> {
        val from = list.indexOfFirst { keyOf(it) == dragged }
        if (from < 0 || rowHeight == 0) return from to from
        return from to (from + (offset / rowHeight).roundToInt()).coerceIn(0, list.lastIndex)
    }
    val (from, to) = target(items)
    LaunchedEffect(to) { if (dragged != null && to != from) haptics.select() }

    // Held near an edge, the list scrolls, and the row with it stays under the finger.
    LaunchedEffect(edge) {
        val list = autoScroll?.list ?: return@LaunchedEffect
        while (edge != 0 && dragged != null) {
            val moved = list.scrollBy(edge * 12f)
            if (moved == 0f) break
            offset += moved
            withFrameNanos { }
        }
    }

    fun stop(commit: Boolean) {
        val (f, t) = target(current)
        dragged = null
        offset = 0f
        edge = 0
        if (commit && f >= 0 && t != f) move(f, t)
    }

    val rowShape = RoundedCornerShape(12.dp)
    Column(modifier) {
        items.forEachIndexed { i, item ->
            val id = keyOf(item)
            key(id) {
                val lifted = id == dragged
                val shift = when {
                    from < 0 || lifted -> 0f
                    from < to && i in (from + 1)..to -> -rowHeight.toFloat()
                    from > to && i in to until from -> rowHeight.toFloat()
                    else -> 0f
                }
                // Rows slide aside while dragging; once it's let go they're simply in their new places.
                val slid by animateFloatAsState(shift, animationSpec = if (from >= 0) spring(stiffness = Spring.StiffnessMediumLow) else snap(), label = "make room")
                val label = handleLabel(item)
                val up = moveUpLabel(item)
                val down = moveDownLabel(item)
                var handleAt by remember { mutableStateOf<LayoutCoordinates?>(null) }
                val handle = Modifier
                    .onGloballyPositioned { handleAt = it }
                    .pointerInput(id) {
                        // Held first, so a thumb scrolling the page over the grips doesn't move rows.
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragged = id
                                offset = 0f
                                haptics.threshold()
                            },
                            onDragEnd = { stop(commit = true) },
                            onDragCancel = { stop(commit = false) },
                        ) { change, amount ->
                            change.consume()
                            offset += amount.y
                            val view = autoScroll?.viewport
                            val y = handleAt?.takeIf { it.isAttached }?.localToWindow(change.position)?.y
                            edge = when {
                                view == null || y == null -> 0
                                y < view.top + EDGE -> -1
                                y > view.bottom - EDGE -> 1
                                else -> 0
                            }
                        }
                    }
                    .semantics {
                        contentDescription = label
                        customActions = listOfNotNull(
                            CustomAccessibilityAction(up) { move(i, i - 1); true }.takeIf { i > 0 },
                            CustomAccessibilityAction(down) { move(i, i + 1); true }.takeIf { i < items.lastIndex },
                        )
                    }
                Box(
                    Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .onSizeChanged { rowHeight = it.height }
                        .graphicsLayer {
                            translationY = if (lifted) offset else slid
                            if (lifted) {
                                shadowElevation = 8.dp.toPx()
                                shape = rowShape
                            }
                        }
                        .background(if (lifted) colors.surface else Color.Transparent, rowShape),
                ) { row(item, handle) }
            }
        }
    }
}

/** How close to the list's top or bottom a dragged row starts it scrolling. */
private const val EDGE = 160f

/** A drag handle: six dots, muted. */
@Composable
internal fun Grip(handle: Modifier) {
    Box(handle.size(44.dp), contentAlignment = Alignment.CenterStart) {
        LineIcon(RoutineIcons.grip, contentDescription = null, size = 18.dp, tint = RoutineTheme.colors.muted, stroke = 3f)
    }
}

/** The swatch beside a routine: the colour of the sky at its start time, as on Today. */
internal fun skyColor(startsAt: LocalTime): Color = when (startsAt.hour) {
    in 4..9 -> Color(0xFFF5BFA8)
    in 10..15 -> Color(0xFFA9D2EE)
    in 16..19 -> Color(0xFFBBA6E0)
    else -> Color(0xFF414889)
}
