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
    fun `with nothing fetched yet, it's loading`() {
        assertEquals(HistoryUiState.Loading, HistoryViewModel(FakeRoutineRepository()).state.value)
    }
}
