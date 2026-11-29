package com.rudnam.routine.feature.routines

import android.content.Intent
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.os.LocaleListCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rudnam.routine.core.datastore.Appearance
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.Connection
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.ui.serverText
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SettingsDestination(snackbar: SnackbarHostState, viewModel: SettingsViewModel = hiltViewModel()) {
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
    // The app's own language (per-app language), or the phone's ("" for that).
    var language by remember { mutableStateOf(AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-')) }
    SettingsScreen(
        state,
        me,
        viewModel,
        appearance,
        language = language,
        onLanguage = {
            language = it
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it))
        },
    )
}

@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    me: Me?,
    actions: SettingsViewModel?,
    appearance: Appearance = Appearance.System,
    language: String = "",
    onLanguage: (String) -> Unit = {},
) {
    val colors = RoutineTheme.colors
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(RoutineSpacing.Gutter),
        verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Section(stringResource(R.string.feature_routines_appearance)) {
                Choice(
                    listOf(
                        Appearance.System to stringResource(R.string.feature_routines_theme_auto),
                        Appearance.Light to stringResource(R.string.feature_routines_theme_light),
                        Appearance.Dark to stringResource(R.string.feature_routines_theme_dark),
                    ),
                    appearance,
                ) { actions?.setAppearance(it) }
                Text(stringResource(R.string.feature_routines_appearance_hint), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                Text(stringResource(R.string.feature_routines_language), style = MaterialTheme.typography.titleSmall)
                Choice(
                    listOf("" to stringResource(R.string.feature_routines_theme_auto), "en" to "English", "ja" to "日本語"),
                    language,
                    onLanguage,
                )
            }
        }
        state.settings?.let { s ->
            item {
                Section(stringResource(R.string.feature_routines_days)) {
                    TimeRow(stringResource(R.string.feature_routines_day_starts), s.dayStartsAt) { actions?.setDayStart(it) }
                    Text(stringResource(R.string.feature_routines_day_starts_hint), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.feature_routines_time_zone, s.timeZone), Modifier.weight(1f))
                        if (actions != null && s.timeZone != actions.deviceZone) {
                            TextButton(onClick = actions::useDeviceZone) { Text(stringResource(R.string.feature_routines_use_zone, actions.deviceZone)) }
                        }
                    }
                }
            }
        }
        me?.let { who ->
            item { ClaudeSection(demo = who.demo, connections = state.connections, onDisconnect = { actions?.disconnect(it) }, website = actions?.websiteSettings) }
        }
        me?.let {
            item {
                Section(stringResource(R.string.feature_routines_account)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(it.email, Modifier.weight(1f), color = colors.muted)
                        TextButton(onClick = { actions?.signOut() }) { Text(stringResource(R.string.feature_routines_sign_out)) }
                    }
                    if (!it.demo) DeleteAccount(it, actions)
                }
            }
        }
    }
}

/**
 * Claude: the apps connected to the routines, each with Disconnect. They're
 * set up on the website (pasting an address into the Claude app is easier
 * on a computer), which a button opens.
 */
@Composable
private fun ClaudeSection(demo: Boolean, connections: List<Connection>?, onDisconnect: (Connection) -> Unit, website: String?) {
    val colors = RoutineTheme.colors
    val context = LocalContext.current
    val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0])
    var disconnecting by remember { mutableStateOf<Connection?>(null) }
    Section("Claude") {
        Text(stringResource(R.string.feature_routines_claude_hint))
        if (demo) {
            Text(stringResource(R.string.feature_routines_claude_demo), style = MaterialTheme.typography.bodySmall, color = colors.muted)
            return@Section
        }
        Text(stringResource(R.string.feature_routines_claude_setup), style = MaterialTheme.typography.bodySmall, color = colors.muted)
        if (website != null) {
            OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, website.toUri())) } }) {
                Text(stringResource(R.string.feature_routines_claude_open))
            }
        }
        when {
            connections == null -> Unit
            connections.isEmpty() -> Text(stringResource(R.string.feature_routines_claude_none), color = colors.muted)
            else -> Column {
                connections.forEach { c ->
                    HorizontalDivider(color = colors.border)
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name)
                            val parts = listOfNotNull(
                                stringResource(R.string.feature_routines_since, dates.format(c.since)),
                                c.lastUsed?.let { stringResource(R.string.feature_routines_last_used, dates.format(it)) } ?: stringResource(R.string.feature_routines_not_used),
                                stringResource(R.string.feature_routines_read_only).takeIf { c.readOnly },
                            )
                            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                        }
                        TextButton(onClick = { disconnecting = c }) { Text(stringResource(R.string.feature_routines_disconnect), color = colors.danger) }
                    }
                }
            }
        }
    }
    disconnecting?.let { c ->
        AlertDialog(
            onDismissRequest = { disconnecting = null },
            title = { Text(stringResource(R.string.feature_routines_disconnect_title, c.name)) },
            text = { Text(stringResource(R.string.feature_routines_disconnect_text)) },
            confirmButton = {
                TextButton(onClick = {
                    disconnecting = null
                    onDisconnect(c)
                }) { Text(stringResource(R.string.feature_routines_disconnect), color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { disconnecting = null }) { Text(stringResource(R.string.feature_routines_cancel)) } },
        )
    }
}

/** A choice of a few, side by side. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(choices: List<Pair<T, String>>, picked: T, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        choices.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = picked == value,
                onClick = { onPick(value) },
                shape = SegmentedButtonDefaults.itemShape(i, choices.size),
            ) { Text(label, maxLines = 1) }
        }
    }
}

/** Deleting the account and everything in it, confirmed with the password (or the email, without one). */
@Composable
private fun DeleteAccount(me: Me, actions: SettingsViewModel?) {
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
        title = { Text(stringResource(R.string.feature_routines_delete_account_title), Modifier.semantics { heading() }) },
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
