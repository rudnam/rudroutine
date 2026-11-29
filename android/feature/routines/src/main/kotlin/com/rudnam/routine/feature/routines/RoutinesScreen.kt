package com.rudnam.routine.feature.routines

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rudnam.routine.core.datastore.Appearance
import com.rudnam.routine.core.designsystem.component.Notice
import com.rudnam.routine.core.designsystem.component.PageLoading
import com.rudnam.routine.core.designsystem.component.ProblemMessage
import com.rudnam.routine.core.designsystem.component.RoutinePanel
import com.rudnam.routine.core.designsystem.component.rememberHaptics
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.Item
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.ui.serverText
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun RoutinesDestination(snackbar: SnackbarHostState, viewModel: RoutinesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.load() }
    val offline = stringResource(R.string.feature_routines_offline)
    val message = state.message?.let { serverText(it) } ?: offline.takeIf { state.offline }
    LaunchedEffect(message) {
        if (message != null) {
            viewModel.messageShown()
            snackbar.showSnackbar(message)
        }
    }
    RoutinesScreen(state, me, viewModel, appearance)
}

@Composable
internal fun RoutinesScreen(state: RoutinesUiState, me: Me?, actions: RoutinesViewModel?, appearance: Appearance = Appearance.System) {
    val routines = state.routines
    when {
        routines == null && state.problem -> ProblemMessage(stringResource(R.string.feature_routines_offline), Modifier.padding(24.dp), onRetry = { actions?.load() })
        routines == null -> PageLoading(Modifier.fillMaxSize())
        else -> {
            val list = rememberLazyListState()
            var adding by rememberSaveable { mutableStateOf(false) }
            // The routines there were before one was made: the new one is the one not among them.
            var before by remember { mutableStateOf<Set<Long>?>(null) }
            val notice = routines.any { it.nudgeAt != null }
            LaunchedEffect(routines) {
                val known = before ?: return@LaunchedEffect
                val i = routines.indexOfFirst { it.id !in known }
                if (i >= 0) {
                    before = null
                    list.animateScrollToItem(i + if (notice) 1 else 0)
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(RoutineSpacing.Gutter),
                verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (notice) item { NotificationsNotice() }
                items(routines, key = { it.id }) { RoutineEditor(it, actions) }
                item { AddRoutineButton { adding = true } }
                item {
                    Section(stringResource(R.string.feature_routines_appearance)) {
                        AppearancePicker(appearance) { actions?.setAppearance(it) }
                        Text(stringResource(R.string.feature_routines_appearance_hint), style = MaterialTheme.typography.bodySmall, color = RoutineTheme.colors.muted)
                    }
                }
                state.settings?.let { s ->
                    item {
                        Section(stringResource(R.string.feature_routines_days)) {
                            TimeRow(stringResource(R.string.feature_routines_day_starts), s.dayStartsAt) { actions?.setDayStart(it) }
                            Text(stringResource(R.string.feature_routines_day_starts_hint), style = MaterialTheme.typography.bodySmall, color = RoutineTheme.colors.muted)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.feature_routines_time_zone, s.timeZone), Modifier.weight(1f))
                                if (actions != null && s.timeZone != actions.deviceZone) {
                                    TextButton(onClick = actions::useDeviceZone) { Text(stringResource(R.string.feature_routines_use_zone, actions.deviceZone)) }
                                }
                            }
                        }
                    }
                }
                me?.let {
                    item {
                        Section(stringResource(R.string.feature_routines_account)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(it.email, Modifier.weight(1f), color = RoutineTheme.colors.muted)
                                TextButton(onClick = { actions?.signOut() }) { Text(stringResource(R.string.feature_routines_sign_out)) }
                            }
                            if (!it.demo) DeleteAccount(it, actions)
                        }
                    }
                }
            }
            if (adding) {
                NewRoutineSheet(
                    onDismiss = { adding = false },
                    onCreate = { name, startsAt, nudgeAt, items, onResult ->
                        before = routines.map { it.id }.toSet()
                        actions?.createRoutine(name, startsAt, nudgeAt, items, onResult) ?: onResult(null)
                    },
                )
            }
        }
    }
}

/** Where the next routine goes: a quiet, full-width slot with a plus. */
@Composable
private fun AddRoutineButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(min = 60.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        LineIcon(RoutineIcons.plus, contentDescription = null, size = 20.dp)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.feature_routines_add_routine))
    }
}

/** Light, dark, or the phone's, side by side. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearancePicker(picked: Appearance, onPick: (Appearance) -> Unit) {
    val choices = listOf(
        Appearance.System to R.string.feature_routines_theme_auto,
        Appearance.Light to R.string.feature_routines_theme_light,
        Appearance.Dark to R.string.feature_routines_theme_dark,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        choices.forEachIndexed { i, (appearance, label) ->
            SegmentedButton(
                selected = picked == appearance,
                onClick = { onPick(appearance) },
                shape = SegmentedButtonDefaults.itemShape(i, choices.size),
            ) { Text(stringResource(label)) }
        }
    }
}

/** Making a routine, in a sheet over the list: nothing is saved until "Create routine". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewRoutineSheet(
    onDismiss: () -> Unit,
    onCreate: (String, LocalTime, LocalTime?, List<String>, (String?) -> Unit) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = RoutineTheme.colors.surface) {
        NewRoutineForm(
            onCancel = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } },
            onCreate = { name, startsAt, nudgeAt, items, onResult ->
                onCreate(name, startsAt, nudgeAt, items) { problem ->
                    onResult(problem)
                    if (problem == null) scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
                }
            },
        )
    }
}

/** The next whole hour: when a new routine shows from, until it's changed. */
private fun nextHour(): LocalTime = LocalTime.now().truncatedTo(ChronoUnit.HOURS).plusHours(1)

/**
 * The new routine's name, when it shows, its reminder and its first items.
 * [onCreate]'s last argument is told null once it's made, or why not.
 */
@Composable
internal fun NewRoutineForm(
    onCancel: () -> Unit,
    onCreate: (String, LocalTime, LocalTime?, List<String>, (String?) -> Unit) -> Unit,
    autoFocus: Boolean = true,
) {
    val colors = RoutineTheme.colors
    var name by rememberSaveable { mutableStateOf("") }
    var startsAt by rememberSaveable { mutableStateOf(nextHour()) }
    var nudgeAt by rememberSaveable { mutableStateOf<LocalTime?>(null) }
    val items = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf() }
    var draft by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val offline = stringResource(R.string.feature_routines_offline)
    val nameFocus = remember { FocusRequester() }
    val itemFocus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { nameFocus.requestFocus() }

    fun addDraft() {
        draft.trim().takeIf { it.isNotEmpty() }?.let { items += it }
        draft = ""
    }

    fun create() {
        if (name.isBlank() || busy) return
        // Typed but not added yet: it's still meant to be in it.
        val all = items.toList() + listOfNotNull(draft.trim().takeIf { it.isNotEmpty() })
        busy = true
        problem = null
        onCreate(name.trim(), startsAt, nudgeAt, all) { refusal ->
            busy = false
            problem = refusal?.let { if (it == RoutinesViewModel.OFFLINE) offline else it }
        }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(RoutineSpacing.InPanel),
    ) {
        Text(stringResource(R.string.feature_routines_new_routine), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(60) },
            modifier = Modifier.fillMaxWidth().focusRequester(nameFocus).testTag("new-routine-name"),
            label = { Text(stringResource(R.string.feature_routines_name)) },
            placeholder = { Text(stringResource(R.string.feature_routines_name_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { itemFocus.requestFocus() }),
        )
        Column {
            TimeRow(stringResource(R.string.feature_routines_shows_from), startsAt) { startsAt = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.feature_routines_reminder), Modifier.weight(1f))
                nudgeAt?.let { at -> TimeButton(at) { nudgeAt = it } }
                Switch(
                    checked = nudgeAt != null,
                    onCheckedChange = { on -> nudgeAt = if (on) startsAt.plusHours(1) else null },
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                nudgeAt?.let { stringResource(R.string.feature_routines_reminder_on, clock.format(it)) }
                    ?: stringResource(R.string.feature_routines_shows_hint, clock.format(startsAt)),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }
        Text(stringResource(R.string.feature_routines_items), style = MaterialTheme.typography.titleSmall)
        if (items.isNotEmpty()) {
            Column {
                items.forEachIndexed { i, item ->
                    HorizontalDivider(color = colors.border)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(24.dp).background(colors.sunken, CircleShape), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = colors.muted)
                        }
                        Text(item, Modifier.weight(1f))
                        IconButton(onClick = { items.removeAt(i) }) {
                            LineIcon(RoutineIcons.close, contentDescription = stringResource(R.string.feature_routines_remove, item), size = 18.dp, tint = colors.muted)
                        }
                    }
                }
                HorizontalDivider(color = colors.border)
            }
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { typed ->
                // A pasted list (one item per line) becomes that many items.
                if ('\n' in typed) {
                    val lines = typed.lines().map { it.replace(Regex("^\\s*(?:[-*•]|\\d+[.)])\\s*"), "").trim().take(60) }.filter { it.isNotEmpty() }
                    items += lines
                    draft = ""
                } else {
                    draft = typed.take(60)
                }
            },
            modifier = Modifier.fillMaxWidth().focusRequester(itemFocus).testTag("new-routine-item"),
            placeholder = { Text(stringResource(if (items.isEmpty()) R.string.feature_routines_item_example else R.string.feature_routines_add_another)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            // Done adds the item and keeps the keyboard up for the next one.
            keyboardActions = KeyboardActions(onDone = { addDraft() }),
            trailingIcon = {
                IconButton(onClick = { addDraft() }, enabled = draft.isNotBlank()) {
                    LineIcon(RoutineIcons.plus, contentDescription = stringResource(R.string.feature_routines_add), size = 20.dp)
                }
            },
        )
        Text(stringResource(R.string.feature_routines_items_hint), style = MaterialTheme.typography.bodySmall, color = colors.muted)
        problem?.let { Text(serverText(it), color = colors.danger, style = MaterialTheme.typography.bodyMedium) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.feature_routines_cancel)) }
            Button(onClick = { create() }, enabled = name.isNotBlank() && !busy) { Text(stringResource(R.string.feature_routines_create)) }
        }
    }
}

/** Reminders need Android 13's notification permission: asked for here, where reminders are set. */
@Composable
private fun NotificationsNotice() {
    if (Build.VERSION.SDK_INT < 33) return
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (granted) return
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Notice(stringResource(R.string.feature_routines_notifications_off))
        Button(onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text(stringResource(R.string.feature_routines_allow_notifications)) }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Column(Modifier.padding(RoutineSpacing.Panel), verticalArrangement = Arrangement.spacedBy(RoutineSpacing.InPanel)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun RoutineEditor(routine: Routine, actions: RoutinesViewModel?) {
    val colors = RoutineTheme.colors
    var renaming by rememberSaveable { mutableStateOf(false) }
    var renamingItem by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var newItem by rememberSaveable(routine.id) { mutableStateOf("") }

    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Column(Modifier.padding(RoutineSpacing.Panel), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(routine.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = { renaming = true }) { LineIcon(RoutineIcons.edit, contentDescription = stringResource(R.string.feature_routines_rename, routine.name), size = 20.dp) }
            }
            TimeRow(stringResource(R.string.feature_routines_shows_from), routine.startsAt) { actions?.setStartsAt(routine, it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.feature_routines_reminder), Modifier.weight(1f))
                routine.nudgeAt?.let { at -> TimeButton(at) { actions?.setNudge(routine, it) } }
                Switch(
                    checked = routine.nudgeAt != null,
                    onCheckedChange = { on -> actions?.setNudge(routine, if (on) routine.startsAt.plusHours(1) else null) },
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                routine.nudgeAt?.let { stringResource(R.string.feature_routines_reminder_on, clock.format(it)) } ?: stringResource(R.string.feature_routines_reminder_off),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            ItemList(
                routine.items,
                onMove = { from, to -> actions?.moveItem(routine, from, to - from) },
                onRename = { renamingItem = it },
                onRemove = { actions?.removeItem(it) },
            )
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newItem,
                    onValueChange = { newItem = it.take(60) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.feature_routines_add_item)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        actions?.addItem(routine, newItem)
                        newItem = ""
                    }),
                )
                Button(onClick = {
                    actions?.addItem(routine, newItem)
                    newItem = ""
                }, enabled = newItem.isNotBlank()) { Text(stringResource(R.string.feature_routines_add)) }
            }
            TextButton(onClick = { deleting = true }, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.feature_routines_delete_routine), color = colors.danger)
            }
        }
    }

    if (renaming) {
        NameDialog(stringResource(R.string.feature_routines_routine_name), routine.name, onDismiss = { renaming = false }) {
            actions?.rename(routine, it)
            renaming = false
        }
    }
    renamingItem?.let { id ->
        routine.items.firstOrNull { it.id == id }?.let { item ->
            NameDialog(stringResource(R.string.feature_routines_item_name), item.name, onDismiss = { renamingItem = null }) {
                actions?.renameItem(id, it)
                renamingItem = null
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.feature_routines_delete_title, routine.name)) },
            text = { Text(stringResource(R.string.feature_routines_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    actions?.deleteRoutine(routine)
                }) { Text(stringResource(R.string.feature_routines_delete), color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.feature_routines_cancel)) } },
        )
    }
}

/**
 * A routine's items, dragged by their handles into another order: the row
 * follows the finger and the others make room; letting go saves the order.
 * TalkBack gets "Move up" and "Move down" actions on each handle instead.
 */
@Composable
private fun ItemList(items: List<Item>, onMove: (Int, Int) -> Unit, onRename: (Long) -> Unit, onRemove: (Long) -> Unit) {
    val colors = RoutineTheme.colors
    val haptics = rememberHaptics()
    val current by rememberUpdatedState(items)
    val move by rememberUpdatedState(onMove)
    var dragged by remember { mutableStateOf<Long?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(0) }

    /** Where the dragged row would go if let go now: rows are one height apart. */
    fun target(list: List<Item>): Pair<Int, Int> {
        val from = list.indexOfFirst { it.id == dragged }
        if (from < 0 || rowHeight == 0) return from to from
        return from to (from + (offset / rowHeight).roundToInt()).coerceIn(0, list.lastIndex)
    }
    val (from, to) = target(items)
    LaunchedEffect(to) { if (dragged != null && to != from) haptics.select() }

    fun stop(commit: Boolean) {
        val (f, t) = target(current)
        dragged = null
        offset = 0f
        if (commit && f >= 0 && t != f) move(f, t)
    }

    val rowShape = RoundedCornerShape(12.dp)
    Column(Modifier.padding(top = 8.dp)) {
        items.forEachIndexed { i, item ->
            key(item.id) {
                val lifted = item.id == dragged
                val shift = when {
                    from < 0 || lifted -> 0f
                    from < to && i in (from + 1)..to -> -rowHeight.toFloat()
                    from > to && i in to until from -> rowHeight.toFloat()
                    else -> 0f
                }
                // Rows slide aside while dragging; once it's let go they're simply in their new places.
                val slid by animateFloatAsState(shift, animationSpec = if (from >= 0) spring(stiffness = Spring.StiffnessMediumLow) else snap(), label = "make room")
                val moveUp = stringResource(R.string.feature_routines_move_up, item.name)
                val moveDown = stringResource(R.string.feature_routines_move_down, item.name)
                val reorder = stringResource(R.string.feature_routines_reorder, item.name)
                Column(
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
                ) {
                    HorizontalDivider(color = if (lifted) Color.Transparent else colors.border)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .pointerInput(item.id) {
                                    detectDragGestures(
                                        onDragStart = {
                                            dragged = item.id
                                            offset = 0f
                                            haptics.threshold()
                                        },
                                        onDragEnd = { stop(commit = true) },
                                        onDragCancel = { stop(commit = false) },
                                    ) { change, amount ->
                                        change.consume()
                                        offset += amount.y
                                    }
                                }
                                .semantics {
                                    contentDescription = reorder
                                    customActions = listOfNotNull(
                                        CustomAccessibilityAction(moveUp) { move(i, i - 1); true }.takeIf { i > 0 },
                                        CustomAccessibilityAction(moveDown) { move(i, i + 1); true }.takeIf { i < items.lastIndex },
                                    )
                                },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            LineIcon(RoutineIcons.grip, contentDescription = null, size = 18.dp, tint = colors.muted, stroke = 3f)
                        }
                        Text(
                            item.name,
                            Modifier.weight(1f).clickable { onRename(item.id) }.padding(vertical = 12.dp),
                        )
                        IconButton(onClick = { onRemove(item.id) }) {
                            LineIcon(RoutineIcons.close, contentDescription = stringResource(R.string.feature_routines_remove, item.name), size = 18.dp)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = colors.border)
    }
}

/** Deleting the account and everything in it, confirmed with the password (or the email, without one). */
@Composable
private fun DeleteAccount(me: Me, actions: RoutinesViewModel?) {
    val colors = RoutineTheme.colors
    var open by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    TextButton(onClick = { open = true }, contentPadding = PaddingValues(0.dp)) {
        Text(stringResource(R.string.feature_routines_delete_account), color = colors.danger)
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.feature_routines_delete_account_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.feature_routines_delete_account_text))
                OutlinedTextField(
                    value = confirm,
                    onValueChange = {
                        confirm = it
                        error = null
                    },
                    label = { Text(stringResource(if (me.hasPassword) R.string.feature_routines_password else R.string.feature_routines_type_email)) },
                    singleLine = true,
                    visualTransformation = if (me.hasPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = if (me.hasPassword) KeyboardType.Password else KeyboardType.Email),
                    isError = error != null,
                    supportingText = error?.let { e -> { Text(serverText(e)) } },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { actions?.deleteAccount(confirm) { error = it } }, enabled = confirm.isNotBlank()) {
                Text(stringResource(R.string.feature_routines_delete_account), color = colors.danger)
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.feature_routines_cancel)) } },
    )
}

@Composable
private fun NameDialog(label: String, start: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.take(60) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (value.isNotBlank()) onSave(value) }),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(value) }, enabled = value.isNotBlank()) { Text(stringResource(R.string.feature_routines_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.feature_routines_cancel)) } },
    )
}

@Composable
private fun TimeRow(label: String, time: LocalTime, onPick: (LocalTime) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TimeButton(time, onPick)
    }
}

/** A time, HH:MM; a tap opens the clock to change it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeButton(time: LocalTime, onPick: (LocalTime) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { picking = true }) { Text(clock.format(time), style = MaterialTheme.typography.titleMedium) }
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
