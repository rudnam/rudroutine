package com.rudnam.routine.feature.history.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.rudnam.routine.feature.history.HistoryDestination
import kotlinx.serialization.Serializable

/** History: the second tab, the website's #/history. */
@Serializable
data object HistoryRoute

fun NavGraphBuilder.historyScreen() {
    composable<HistoryRoute> { HistoryDestination() }
}
