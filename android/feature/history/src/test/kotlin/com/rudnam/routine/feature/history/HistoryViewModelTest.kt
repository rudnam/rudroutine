package com.rudnam.routine.feature.history

import com.rudnam.routine.core.testing.FakeRoutineRepository
import com.rudnam.routine.core.testing.MainDispatcherRule
import com.rudnam.routine.core.testing.Sample
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HistoryViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `history fetched before shows at once, without a spinner`() = runTest {
        val repo = FakeRoutineRepository().apply { history() }
        assertEquals(HistoryUiState.Ready(Sample.history), HistoryViewModel(repo).state.value)
    }

    @Test
    fun `a habit opens its whole history, and closes`() = runTest {
        val vm = HistoryViewModel(FakeRoutineRepository())
        vm.open(Sample.habit.id)
        assertEquals(Sample.habit.id to HabitUiState.Ready(Sample.habit), vm.habit.value)
        vm.open(999)
        assertEquals(999L to HabitUiState.Problem, vm.habit.value)
        vm.close()
        assertEquals(null, vm.habit.value)
    }

    @Test
    fun `with nothing fetched yet, it's loading`() {
        assertEquals(HistoryUiState.Loading, HistoryViewModel(FakeRoutineRepository()).state.value)
    }
}
