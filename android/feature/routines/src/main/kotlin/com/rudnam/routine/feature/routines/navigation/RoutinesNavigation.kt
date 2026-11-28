package com.rudnam.routine.feature.routines.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.rudnam.routine.feature.routines.RoutinesDestination
import kotlinx.serialization.Serializable

/** Routines: the third tab, the website's #/routines. */
@Serializable
data object RoutinesRoute

fun NavGraphBuilder.routinesScreen(snackbar: SnackbarHostState) {
    composable<RoutinesRoute> { RoutinesDestination(snackbar) }
}
