package com.rudnam.routine.feature.routines.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.rudnam.routine.feature.routines.SettingsDestination
import kotlinx.serialization.Serializable

/** Settings: the fourth tab, the website's #/settings. */
@Serializable
data object SettingsRoute

fun NavGraphBuilder.settingsScreen(snackbar: SnackbarHostState) {
    composable<SettingsRoute> { SettingsDestination(snackbar) }
}
