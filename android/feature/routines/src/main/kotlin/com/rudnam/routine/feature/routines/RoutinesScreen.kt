package com.rudnam.routine.feature.routines

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.ui.serverText
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun RoutinesDestination(snackbar: SnackbarHostState, viewModel: RoutinesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.load() }
    val offline = stringResource(R.string.feature_routines_offline)
    val message = state.message?.let { serverText(it) } ?: offline.takeIf { state.offline }
    LaunchedEffect(message) {
        if (message != null) {
            viewModel.messageShown()
            snackbar.showSnackbar(message)
        }
    }
    RoutinesScreen(state, me, viewModel)
}

@Composable
internal fun RoutinesScreen(state: RoutinesUiState, me: Me?, actions: RoutinesViewModel?) {
    val routines = state.routines
    when {
        routines == null && state.problem -> ProblemMessage(stringResource(R.string.feature_routines_offline), Modifier.padding(24.dp), onRetry = { actions?.load() })
        routines == null -> PageLoading(Modifier.fillMaxSize())
        else -> {
            val newName = stringResource(R.string.feature_routines_new_routine)
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(RoutineSpacing.Gutter),
                verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (routines.any { it.nudgeAt != null }) item { NotificationsNotice() }
                items(routines, key = { it.id }) { RoutineEditor(it, actions) }
                item {
                    OutlinedButton(onClick = { actions?.addRoutine(newName) }, Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                        Text(stringResource(R.string.feature_routines_add_routine))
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
                    onCheckedChange = { on -> actions?.setNudge(routine, if (on) LocalTime.of(9, 0) else null) },
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                routine.nudgeAt?.let { stringResource(R.string.feature_routines_reminder_on, clock.format(it)) } ?: stringResource(R.string.feature_routines_reminder_off),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            Column(Modifier.padding(top = 8.dp)) {
                routine.items.forEachIndexed { i, item ->
                    HorizontalDivider(color = colors.border)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.name,
                            Modifier.weight(1f).clickable { renamingItem = item.id }.padding(vertical = 12.dp),
                        )
                        IconButton(onClick = { actions?.moveItem(routine, i, -1) }, enabled = i > 0) {
                            LineIcon(RoutineIcons.upArrow, contentDescription = stringResource(R.string.feature_routines_move_up, item.name), size = 18.dp)
                        }
                        IconButton(onClick = { actions?.moveItem(routine, i, 1) }, enabled = i < routine.items.lastIndex) {
                            LineIcon(RoutineIcons.downArrow, contentDescription = stringResource(R.string.feature_routines_move_down, item.name), size = 18.dp)
                        }
                        IconButton(onClick = { actions?.removeItem(item.id) }) {
                            LineIcon(RoutineIcons.close, contentDescription = stringResource(R.string.feature_routines_remove, item.name), size = 18.dp)
                        }
                    }
                }
                HorizontalDivider(color = colors.border)
            }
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
