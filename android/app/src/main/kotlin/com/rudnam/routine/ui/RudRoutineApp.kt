package com.rudnam.routine.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rudnam.routine.R
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineMotion
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.feature.history.navigation.HistoryRoute
import com.rudnam.routine.feature.history.navigation.historyScreen
import com.rudnam.routine.feature.routines.navigation.RoutinesRoute
import com.rudnam.routine.feature.routines.navigation.SettingsRoute
import com.rudnam.routine.feature.routines.navigation.routinesScreen
import com.rudnam.routine.feature.routines.navigation.settingsScreen
import com.rudnam.routine.feature.signin.navigation.SignInRoute
import com.rudnam.routine.feature.signin.navigation.signInScreen
import com.rudnam.routine.feature.today.navigation.TodayRoute
import com.rudnam.routine.feature.today.navigation.todayScreen
import com.rudnam.routine.update.PlayUpdates
import com.rudnam.routine.update.UpdateNotice
import kotlin.math.sign
import kotlin.reflect.KClass

/** A tab at the bottom: Today, History, Routines, Settings (the website's tab bar). */
private enum class Tab(val route: Any, val routeClass: KClass<*>, val label: Int, val icon: String) {
    Today(TodayRoute, TodayRoute::class, R.string.tab_today, RoutineIcons.today),
    History(HistoryRoute, HistoryRoute::class, R.string.tab_history, RoutineIcons.calendar),
    Routines(RoutinesRoute, RoutinesRoute::class, R.string.tab_routines, RoutineIcons.records),
    Settings(SettingsRoute, SettingsRoute::class, R.string.tab_settings, RoutineIcons.sliders),
}

/**
 * The app: signing in when nobody is; otherwise four tabs. It follows the
 * session, so signing in or out (here, or by the server) switches between them.
 * Above the tabs, a newer build from Play is offered ([updates]).
 */
@Composable
fun RudRoutineApp(signedIn: Boolean, updates: PlayUpdates? = null) {
    if (!signedIn) {
        val nav = rememberNavController()
        NavHost(nav, startDestination = SignInRoute()) { signInScreen() }
        return
    }
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    // Today's "Make a routine" opens Routines with the new-routine sheet up.
    var makeRoutine by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = RoutineTheme.colors.ground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { TabBar(nav) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        // The keyboard covers the tab bar, then the screen above it: the screen
        // shrinks by the part above the tab bar, so a focused field stays in sight.
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().statusBarsPadding()) {
            updates?.let { UpdateNotice(it) }
            NavHost(
                nav,
                startDestination = TodayRoute,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { tabIn(direction(initialState, targetState)) },
                exitTransition = { tabOut(direction(initialState, targetState)) },
                popEnterTransition = { tabIn(direction(initialState, targetState)) },
                popExitTransition = { tabOut(direction(initialState, targetState)) },
            ) {
                todayScreen(snackbar, onMakeRoutine = {
                    makeRoutine = true
                    go(nav, Tab.Routines)
                })
                historyScreen()
                routinesScreen(snackbar, startAdding = { makeRoutine }, onStartedAdding = { makeRoutine = false })
                settingsScreen(snackbar)
            }
        }
    }
}

@Composable
private fun TabBar(nav: NavHostController) {
    val entry by nav.currentBackStackEntryAsState()
    val colors = RoutineTheme.colors
    NavigationBar(containerColor = colors.surface) {
        Tab.entries.forEach { tab ->
            val selected = entry?.destination?.hasRoute(tab.routeClass) == true
            NavigationBarItem(
                selected = selected,
                onClick = { go(nav, tab) },
                icon = { LineIcon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
                // As the website's tab bar: the tab you're on sits in an ink pill.
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.onAction,
                    selectedTextColor = colors.text,
                    indicatorColor = colors.action,
                    unselectedIconColor = colors.muted,
                    unselectedTextColor = colors.muted,
                ),
            )
        }
    }
}

/** 1 to a tab further right, -1 to one further left, 0 if either isn't a tab. */
private fun direction(from: NavBackStackEntry, to: NavBackStackEntry): Int {
    val a = Tab.entries.indexOfFirst { from.destination.hasRoute(it.routeClass) }
    val b = Tab.entries.indexOfFirst { to.destination.hasRoute(it.routeClass) }
    return if (a < 0 || b < 0) 0 else (b - a).sign
}

/*
 * Another tab, as on the website: the old page fades out at once while the new one slides
 * in a little from the side the tabs go, quick to start and gentle to land. (Navigation's
 * own default is a 700 ms crossfade, which made every tab feel slow.)
 */
private const val TAB_IN = 240
private const val TAB_IN_DELAY = 30
private const val TAB_OUT = 90

private fun tabIn(direction: Int): EnterTransition =
    fadeIn(tween(TAB_IN - TAB_IN_DELAY, delayMillis = TAB_IN_DELAY, easing = RoutineMotion.EmphasizedDecelerate)) +
        slideInHorizontally(tween(TAB_IN, easing = RoutineMotion.EmphasizedDecelerate)) { w -> direction * w / 16 }

private fun tabOut(direction: Int): ExitTransition =
    fadeOut(tween(TAB_OUT, easing = LinearEasing)) +
        slideOutHorizontally(tween(TAB_OUT, easing = LinearEasing)) { w -> -direction * w / 32 }

private fun go(nav: NavHostController, tab: Tab) {
    nav.navigate(tab.route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
