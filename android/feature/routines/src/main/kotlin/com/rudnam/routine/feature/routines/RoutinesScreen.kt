package com.rudnam.routine.feature.routines

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rudnam.routine.core.designsystem.component.Notice
import com.rudnam.routine.core.designsystem.component.PageLoading
import com.rudnam.routine.core.designsystem.component.ProblemMessage
import com.rudnam.routine.core.designsystem.component.RoutinePanel
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.EveryDay
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.ui.serverText
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import java.time.temporal.ChronoUnit

@Composable
fun RoutinesDestination(
    snackbar: SnackbarHostState,
    startAdding: Boolean = false,
    onStartedAdding: () -> Unit = {},
    viewModel: RoutinesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.load() }
    val offline = stringResource(R.string.feature_routines_offline)
    val message = state.message?.let { serverText(it) } ?: offline.takeIf { state.offline }
    LaunchedEffect(message) {
        if (message != null) {
            viewModel.messageShown()
            snackbar.showSnackbar(message)
        }
    }
    // Something taken out: "Undo" for a few seconds; gone unpressed, it's sent.
    val removal = state.removal
    val removedText = when (removal) {
        is Removal.OfItem -> stringResource(R.string.feature_routines_removed, removal.item.name)
        is Removal.OfRoutine -> stringResource(R.string.feature_routines_deleted, removal.routine.name)
        null -> null
    }
    val undo = stringResource(R.string.feature_routines_undo)
    LaunchedEffect(removal) {
        if (removal == null || removedText == null) return@LaunchedEffect
        // Offered for as long as the website offers it; gone unpressed (or timed out), it's sent.
        val result = withTimeoutOrNull(RoutinesViewModel.UNDO_FOR) {
            snackbar.showSnackbar(removedText, actionLabel = undo, duration = SnackbarDuration.Indefinite)
        }
        if (result == SnackbarResult.ActionPerformed) viewModel.undo() else viewModel.removalShown(removal)
    }
    RoutinesScreen(state, viewModel, startAdding = startAdding, onStartedAdding = onStartedAdding)
}

@Composable
internal fun RoutinesScreen(
    state: RoutinesUiState,
    actions: RoutinesViewModel?,
    startOpen: Set<Long> = emptySet(),
    startAdding: Boolean = false,
    onStartedAdding: () -> Unit = {},
) {
    val routines = state.routines
    when {
        routines == null && state.problem -> ProblemMessage(stringResource(R.string.feature_routines_offline), Modifier.padding(24.dp), onRetry = { actions?.load() })
        routines == null -> PageLoading(Modifier.fillMaxSize())
        else -> {
            val list = rememberLazyListState()
            val autoScroll = remember(list) { AutoScroll(list) }
            var adding by rememberSaveable { mutableStateOf(false) }
            // Today's "Make a routine": the sheet opens, once.
            LaunchedEffect(startAdding) {
                if (startAdding) {
                    adding = true
                    onStartedAdding()
                }
            }
            // Which routines are open for editing (the one just made opens).
            var open by rememberSaveable { mutableStateOf(startOpen.toList()) }
            // The routines there were before one was made: the new one is the one not among them.
            var before by remember { mutableStateOf<Set<Long>?>(null) }
            val notice = routines.any { it.nudgeAt != null }
            LaunchedEffect(routines) {
                val known = before ?: return@LaunchedEffect
                val i = routines.indexOfFirst { it.id !in known }
                if (i >= 0) {
                    before = null
                    open = open + routines[i].id
                    list.animateScrollToItem(i + if (notice) 1 else 0)
                }
            }
            LazyColumn(
                Modifier.fillMaxSize().autoScrollViewport(autoScroll),
                state = list,
                contentPadding = PaddingValues(RoutineSpacing.Gutter),
                verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (notice) item { NotificationsNotice() }
                items(routines, key = { it.id }) { r ->
                    RoutineCard(
                        r,
                        open = r.id in open,
                        onToggle = { open = if (r.id in open) open - r.id else open + r.id },
                        actions = actions,
                        autoScroll = autoScroll,
                    )
                }
                item { AddRoutineButton { adding = true } }
            }
            if (adding) {
                NewRoutineSheet(
                    onDismiss = { adding = false },
                    onCreate = { draft, onResult ->
                        before = routines.map { it.id }.toSet()
                        actions?.createRoutine(draft.name, draft.startsAt, draft.nudgeAt, draft.weekdays, draft.items, onResult) ?: onResult(null)
                    },
                )
            }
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

/**
 * A routine: a row saying what it is (when, which days, how many items)
 * that opens into its editor. Changes save as they're made.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RoutineCard(routine: Routine, open: Boolean, onToggle: () -> Unit, actions: RoutinesViewModel?, autoScroll: AutoScroll?) {
    val colors = RoutineTheme.colors
    var newItem by rememberSaveable(routine.id) { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    // Each item added pushes the field down a row: while typing in it, it's brought back above the keyboard.
    val addRow = remember { BringIntoViewRequester() }
    var typing by remember { mutableStateOf(false) }
    LaunchedEffect(routine.items.size) {
        if (!typing) return@LaunchedEffect
        withFrameNanos { }
        addRow.bringIntoView()
    }
    fun addItem() {
        actions?.addItem(routine, newItem)
        newItem = ""
    }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    val meta = listOf(
        stringResource(R.string.feature_routines_from, clock.format(routine.startsAt)),
        daysSummary(routine.weekdays),
        pluralStringResource(R.plurals.feature_routines_items_count, routine.items.size, routine.items.size),
    ).joinToString(" · ")
    val openState = stringResource(if (open) R.string.feature_routines_open else R.string.feature_routines_closed)

    RoutinePanel(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .semantics { stateDescription = openState }
                .padding(horizontal = RoutineSpacing.Panel, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(18.dp).background(skyColor(routine.startsAt), CircleShape))
            Column(Modifier.weight(1f)) {
                Text(routine.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.muted)
            }
            LineIcon(RoutineIcons.expand, contentDescription = null, size = 20.dp, tint = colors.muted, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(
                Modifier.padding(start = RoutineSpacing.Panel, end = RoutineSpacing.Panel, bottom = RoutineSpacing.Panel),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Edited in place, as on the website: Done (or leaving the field) saves it.
                NameField(routine.name, onRename = { actions?.rename(routine, it) }) { value, onValue, field ->
                    OutlinedTextField(
                        value = value,
                        onValueChange = onValue,
                        modifier = field.fillMaxWidth().padding(bottom = 8.dp),
                        label = { Text(stringResource(R.string.feature_routines_routine_name)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    )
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
                Text(stringResource(R.string.feature_routines_days_of_week), Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
                WeekdayPicker(routine.weekdays) { actions?.setWeekdays(routine, it) }
                ReorderableColumn(
                    routine.items,
                    keyOf = { it.id },
                    onMove = { from, to -> actions?.moveItem(routine, from, to) },
                    handleLabel = { stringResource(R.string.feature_routines_reorder, it.name) },
                    moveUpLabel = { stringResource(R.string.feature_routines_move_up, it.name) },
                    moveDownLabel = { stringResource(R.string.feature_routines_move_down, it.name) },
                    modifier = Modifier.padding(top = 12.dp),
                    autoScroll = autoScroll,
                ) { item, handle ->
                    Column {
                        HorizontalDivider(color = colors.border)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Grip(handle)
                            InlineName(
                                item.name,
                                label = stringResource(R.string.feature_routines_item_name),
                                onRename = { actions?.renameItem(item.id, it) },
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { actions?.removeItem(routine, item) }) {
                                LineIcon(RoutineIcons.close, contentDescription = stringResource(R.string.feature_routines_remove, item.name), size = 18.dp)
                            }
                        }
                    }
                }
                HorizontalDivider(color = colors.border)
                Row(Modifier.bringIntoViewRequester(addRow).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newItem,
                        onValueChange = { newItem = it.take(60) },
                        modifier = Modifier.weight(1f).onFocusChanged { typing = it.isFocused },
                        placeholder = { Text(stringResource(R.string.feature_routines_add_item)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addItem() }),
                    )
                    Button(onClick = { addItem() }, enabled = newItem.isNotBlank()) { Text(stringResource(R.string.feature_routines_add)) }
                }
                // No "Are you sure?": it can be undone for a few seconds.
                TextButton(onClick = { actions?.deleteRoutine(routine) }, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.feature_routines_delete_routine), color = colors.danger)
                }
            }
        }
    }
}

/** What the new-routine form makes. */
internal data class RoutineDraft(val name: String, val startsAt: LocalTime, val nudgeAt: LocalTime?, val weekdays: Set<Int>, val items: List<String>)

/** Making a routine, in a sheet over the list: nothing is saved until "Create routine". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewRoutineSheet(onDismiss: () -> Unit, onCreate: (RoutineDraft, (String?) -> Unit) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = RoutineTheme.colors.surface) {
        NewRoutineForm(
            onCancel = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } },
            onCreate = { draft, onResult ->
                onCreate(draft) { problem ->
                    onResult(problem)
                    if (problem == null) scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
                }
            },
        )
    }
}

/** The next whole hour: when a new routine shows from, until it's changed. */
private fun nextHour(): LocalTime = LocalTime.now().truncatedTo(ChronoUnit.HOURS).plusHours(1)

/** A pasted list, one item per line, without its bullets or numbers. */
internal fun pastedLines(text: String): List<String> =
    text.lines().map { it.replace(Regex("^\\s*(?:[-*•]|\\d+[.)])\\s*"), "").trim().take(60) }.filter { it.isNotEmpty() }

/** An item drafted in the form; [id] tells two of the same name apart while dragging. */
private data class DraftItem(val id: Long, val name: String)

/**
 * The new routine's name, when it shows, its days, its reminder and its
 * first items (dragged into order by their handles). [onCreate]'s second
 * argument is told null once it's made, or why not.
 */
@Composable
internal fun NewRoutineForm(onCancel: () -> Unit, onCreate: (RoutineDraft, (String?) -> Unit) -> Unit, autoFocus: Boolean = true) {
    val colors = RoutineTheme.colors
    var name by rememberSaveable { mutableStateOf("") }
    var startsAt by rememberSaveable { mutableStateOf(nextHour()) }
    var nudgeAt by rememberSaveable { mutableStateOf<LocalTime?>(null) }
    var weekdays by rememberSaveable { mutableStateOf(EveryDay.toList()) }
    var nextId by rememberSaveable { mutableStateOf(0L) }
    val items = rememberSaveable(
        saver = listSaver<SnapshotStateList<DraftItem>, String>(
            save = { list -> list.map { it.name } },
            restore = { names -> mutableStateListOf<DraftItem>().apply { names.forEachIndexed { i, n -> add(DraftItem(-1L - i, n)) } } },
        ),
    ) { mutableStateListOf() }
    var draft by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val offline = stringResource(R.string.feature_routines_offline)
    val nameFocus = remember { FocusRequester() }
    val itemFocus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { nameFocus.requestFocus() }

    fun add(names: List<String>) {
        names.forEach { items += DraftItem(nextId++, it) }
    }

    fun addDraft() {
        draft.trim().takeIf { it.isNotEmpty() }?.let { add(listOf(it)) }
        draft = ""
    }

    fun create() {
        if (name.isBlank() || busy) return
        // Typed but not added yet: it's still meant to be in it.
        val all = items.map { it.name } + listOfNotNull(draft.trim().takeIf { it.isNotEmpty() })
        busy = true
        problem = null
        onCreate(RoutineDraft(name.trim(), startsAt, nudgeAt, weekdays.toSet(), all)) { refusal ->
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
        Text(stringResource(R.string.feature_routines_days_of_week), style = MaterialTheme.typography.titleSmall)
        WeekdayPicker(weekdays.toSet()) { weekdays = it.sorted() }
        Text(stringResource(R.string.feature_routines_items), style = MaterialTheme.typography.titleSmall)
        if (items.isNotEmpty()) {
            Column {
                ReorderableColumn(
                    items.toList(),
                    keyOf = { it.id },
                    onMove = { from, to -> items.add(to, items.removeAt(from)) },
                    handleLabel = { stringResource(R.string.feature_routines_reorder, it.name) },
                    moveUpLabel = { stringResource(R.string.feature_routines_move_up, it.name) },
                    moveDownLabel = { stringResource(R.string.feature_routines_move_down, it.name) },
                ) { item, handle ->
                    Column {
                        HorizontalDivider(color = colors.border)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Grip(handle)
                            Text(item.name, Modifier.weight(1f))
                            IconButton(onClick = { items.remove(item) }) {
                                LineIcon(RoutineIcons.close, contentDescription = stringResource(R.string.feature_routines_remove, item.name), size = 18.dp, tint = colors.muted)
                            }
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
                    add(pastedLines(typed))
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
        problem?.let { Text(serverText(it), color = colors.danger, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.feature_routines_cancel)) }
            Button(onClick = { create() }, enabled = name.isNotBlank() && !busy) { Text(stringResource(R.string.feature_routines_create)) }
        }
    }
}
