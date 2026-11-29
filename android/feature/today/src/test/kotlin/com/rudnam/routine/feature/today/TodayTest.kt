package com.rudnam.routine.feature.today

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.testing.FakeRoutineRepository
import com.rudnam.routine.core.testing.MainDispatcherRule
import com.rudnam.routine.core.testing.Sample
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class TodayTest {
    @get:Rule
    val main = MainDispatcherRule()

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `once today shows, the other tabs and the day before are fetched ahead`() = runTest {
        val repo = FakeRoutineRepository()
        TodayViewModel(repo)
        assertNotNull(repo.lastHistory)
        assertNotNull(repo.lastRoutines)
        assertNotNull(repo.lastSettings)
        assertNotNull(repo.lastDay(Sample.today.day.minusDays(1)))
    }

    @Test
    fun `a tick shows at once and is kept`() = runTest {
        val repo = FakeRoutineRepository()
        val vm = TodayViewModel(repo)
        vm.setDone(13, true)
        assertTrue(repo.today.value!!.routines[0].items.first { it.id == 13L }.done)
    }

    @Test
    fun `a tick the server refuses is taken back, and the snackbar says why`() = runTest {
        val repo = FakeRoutineRepository().apply { nextResult = ChangeResult.Refused("no such item") }
        val vm = TodayViewModel(repo)
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.setDone(13, true)
        assertFalse(repo.today.value!!.routines[0].items.first { it.id == 13L }.done)
        assertEquals(TodayProblem.Server("no such item"), vm.state.value.problem)
        job.cancel()
    }

    @Test
    fun `a past day can be opened and left`() = runTest {
        val vm = TodayViewModel(FakeRoutineRepository())
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        vm.previousDay()
        assertNotNull(vm.state.value.pastDay)
        assertEquals(Sample.day.minusDays(1), vm.state.value.shown?.day)
        vm.backToToday()
        assertNull(vm.state.value.pastDay)
        job.cancel()
    }

    private fun shot(name: String, state: TodayUiState, dark: Boolean = false) {
        compose.setContent { RoutineTheme(darkTheme = dark) { TodayScreen(state, actions = null, onMakeRoutine = {}) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/today-$name.png")
    }

    @Test
    fun today() = shot("morning", TodayUiState(today = Sample.today, loading = false))

    @Test
    fun dark() = shot("morning-dark", TodayUiState(today = Sample.today, loading = false), dark = true)

    @Test
    @Config(qualifiers = "ja-w411dp-h891dp-xxhdpi")
    fun japanese() = shot("morning-ja", TodayUiState(today = Sample.today, loading = false))

    @Test
    fun finished() = shot(
        "finished",
        TodayUiState(
            today = Sample.today.copy(routines = Sample.today.routines.map { r -> if (r.id == 1L) r.copy(items = r.items.map { it.copy(done = true) }) else r }),
            opened = 2,
            loading = false,
        ),
    )

    @Test
    fun pastDay() = shot("past-day", TodayUiState(today = Sample.today, pastDay = Sample.today.copy(day = Sample.day.minusDays(1)), loading = false))
}
