package com.rudnam.routine.core.designsystem.theme

import androidx.compose.ui.unit.dp

/**
 * The app's spacing, the same as the website's (`--space` and the cards' padding in
 * web/src/styles.css), so every page lines up on one edge and breathes the same.
 */
object RoutineSpacing {
    /** From the screen's edge to the pages' panels. */
    val Gutter = 16.dp

    /** Between one panel and the next in a page's list. */
    val Gap = 16.dp

    /** Inside a panel, from its edge to what's in it. */
    val Panel = 20.dp

    /** Between the things inside a panel (a title, a field, a hint). */
    val InPanel = 12.dp
}
