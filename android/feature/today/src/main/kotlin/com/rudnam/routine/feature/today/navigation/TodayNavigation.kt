package com.rudnam.routine.feature.today.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.rudnam.routine.feature.today.TodayDestination
import kotlinx.serialization.Serializable

/** Today: the app's first tab, the website's #/. */
@Serializable
data object TodayRoute

fun NavGraphBuilder.todayScreen(snackbar: SnackbarHostState, onMakeRoutine: () -> Unit) {
    composable<TodayRoute> { TodayDestination(snackbar, onMakeRoutine) }
}
