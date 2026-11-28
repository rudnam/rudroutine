package com.rudnam.routine.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.rudnam.routine.core.designsystem.theme.RoutineTheme

/**
 * A panel, the design's container for lists and summaries: the surface colour on the ground,
 * with no outline (as the website's .card). Material 3's outlined card, its outline cleared.
 */
@Composable
fun RoutinePanel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.outlinedCardColors(containerColor = RoutineTheme.colors.surface)
    val border = BorderStroke(0.dp, Color.Transparent)
    if (onClick != null) {
        OutlinedCard(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.medium, colors = colors, border = border, content = content)
    } else {
        OutlinedCard(modifier = modifier, shape = MaterialTheme.shapes.medium, colors = colors, border = border, content = content)
    }
}
