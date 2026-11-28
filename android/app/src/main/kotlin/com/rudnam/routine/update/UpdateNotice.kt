package com.rudnam.routine.update

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rudnam.routine.R
import com.rudnam.routine.core.designsystem.theme.RoutineTheme

/** A newer build from Play, above every tab: Update or Later; once downloaded, Restart. */
@Composable
fun UpdateNotice(updates: PlayUpdates, modifier: Modifier = Modifier) {
    val state by updates.state.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }
    AnimatedVisibility(state != UpdateState.None, modifier, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        UpdateNoticeContent(state, onUpdate = { updates.start(launcher) }, onLater = updates::later, onRestart = updates::restart)
    }
}

@Composable
internal fun UpdateNoticeContent(state: UpdateState, onUpdate: () -> Unit, onLater: () -> Unit, onRestart: () -> Unit) {
    val colors = RoutineTheme.colors
    Row(
        Modifier
            .padding(start = 14.dp, end = 14.dp, top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val text = when (state) {
            is UpdateState.Available -> R.string.update_available
            UpdateState.Downloading -> R.string.update_downloading
            else -> R.string.update_ready
        }
        Text(stringResource(text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.text)
        when (state) {
            is UpdateState.Available -> {
                TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) }
                Button(onClick = onUpdate) { Text(stringResource(R.string.update_now)) }
            }
            UpdateState.Ready -> Button(onClick = onRestart) { Text(stringResource(R.string.update_restart)) }
            else -> Unit
        }
    }
}
