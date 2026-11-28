package com.rudnam.routine.feature.routines

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.testing.Sample
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp-xxhdpi")
class RoutinesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun routines() {
        val state = RoutinesUiState(routines = Sample.routines, settings = DaySettings("Asia/Tokyo", LocalTime.of(4, 0)))
        compose.setContent { RoutineTheme { RoutinesScreen(state, Me("francis@example.com", true, false, false), actions = null) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/routines.png")
    }
}
