package com.rudnam.routine.core.designsystem.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rudnam.routine.core.designsystem.R
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineTheme

/**
 * Every page's top bar: its title, a way back on pages below a tab (always called "Back",
 * since the same page can be opened from more than one place), and the page's actions.
 * It takes the panel colour once the page scrolls under it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineTopBar(
    title: @Composable () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = title,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) { LineIcon(RoutineIcons.back, contentDescription = stringResource(R.string.designsystem_back)) }
            }
        },
        actions = actions,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = RoutineTheme.colors.surface),
    )
}
