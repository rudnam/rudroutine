package com.rudnam.routine.update

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rudnam.routine.R
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import kotlinx.coroutines.launch

/**
 * A newer build from Play, above every tab: Update or Later. Update opens
 * Play's own update screen, which installs it and reopens the app; if Play
 * has nothing to install after all, the app's Play Store page opens.
 */
@Composable
fun UpdateNotice(updates: PlayUpdates, modifier: Modifier = Modifier) {
    val state by updates.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    AnimatedVisibility(state is UpdateState.Available, modifier, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        UpdateNoticeContent(
            onUpdate = {
                val activity = context.findActivity() ?: return@UpdateNoticeContent
                scope.launch {
                    if (!updates.start(activity)) {
                        val page = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=${activity.packageName}".toUri())
                        runCatching { activity.startActivity(page) }
                    }
                }
            },
            onLater = updates::later,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
internal fun UpdateNoticeContent(onUpdate: () -> Unit, onLater: () -> Unit) {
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
        Text(stringResource(R.string.update_available), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.text)
        TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) }
        Button(onClick = onUpdate) { Text(stringResource(R.string.update_now)) }
    }
}
