package com.rudnam.routine.feature.routines

import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.Connection
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.Me
import com.rudnam.routine.core.testing.Sample
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp-xxhdpi")
class RoutinesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun routines() {
        // Folded, and one opened to edit.
        val state = RoutinesUiState(routines = Sample.routines)
        compose.setContent { RoutineTheme { RoutinesScreen(state, actions = null, startOpen = setOf(Sample.routines.first().id)) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/routines.png")
    }

    @Test
    fun newRoutine() {
        compose.setContent {
            RoutineTheme(darkTheme = true) {
                Surface(color = RoutineTheme.colors.surface) {
                    NewRoutineForm(onCancel = {}, onCreate = { _, _ -> }, autoFocus = false)
                }
            }
        }
        compose.onNodeWithTag("new-routine-name").performTextInput("Gym")
        compose.onNodeWithTag("new-routine-item").performTextInput("Pack shoes\nFill water bottle\nTowel\n")
        compose.onNodeWithText("Towel").assertExists()
        compose.onNodeWithText("Create routine").assertIsEnabled()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/new-routine.png")
    }

    @Test
    fun settings() {
        val state = SettingsUiState(
            settings = DaySettings("Asia/Tokyo", LocalTime.of(4, 0)),
            connections = listOf(Connection(1, "Claude", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 28), readOnly = false)),
        )
        compose.setContent { RoutineTheme { SettingsScreen(state, Me("francis@example.com", true, false, false), actions = null, language = "en") } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/settings.png")
    }
}
