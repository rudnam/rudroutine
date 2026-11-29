package com.rudnam.routine.feature.routines.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.rudnam.routine.feature.routines.RoutinesDestination
import kotlinx.serialization.Serializable

/** Routines: the third tab, the website's #/routines. */
@Serializable
data object RoutinesRoute

/**
 * [startAdding]: Today's "Make a routine" came here, so the new-routine sheet
 * opens; [onStartedAdding] says it did, so it opens only once.
 */
fun NavGraphBuilder.routinesScreen(snackbar: SnackbarHostState, startAdding: () -> Boolean = { false }, onStartedAdding: () -> Unit = {}) {
    composable<RoutinesRoute> { RoutinesDestination(snackbar, startAdding(), onStartedAdding) }
}
