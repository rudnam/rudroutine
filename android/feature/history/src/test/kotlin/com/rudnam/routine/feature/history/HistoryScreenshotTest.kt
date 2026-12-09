package com.rudnam.routine.feature.history

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.testing.Sample
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class HistoryScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun shot(name: String, dark: Boolean = false, pastOpen: Boolean = false) {
        compose.setContent { RoutineTheme(darkTheme = dark) { HistoryScreen(HistoryUiState.Ready(Sample.history), pastOpenAtFirst = pastOpen) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/history-$name.png")
    }

    @Test
    fun history() = shot("weeks")

    @Test
    fun dark() = shot("weeks-dark", dark = true)

    @Test
    fun past() = shot("past", pastOpen = true)

    @Test
    fun habit() {
        compose.setContent { RoutineTheme { HabitScreen(HabitUiState.Ready(Sample.habit), onBack = {}) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/history-habit.png")
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-xxhdpi")
    fun narrow() = shot("weeks-narrow")
}
