package com.rudnam.routine.feature.history

import com.rudnam.routine.core.model.Habit
import com.rudnam.routine.core.model.HabitDay
import com.rudnam.routine.core.model.HabitRoutine
import com.rudnam.routine.core.model.Habits
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RowStartTest {
    private val today = LocalDate.of(2026, 12, 9)

    private fun habits(blank: Int) = Habits(
        from = today.minusDays(34),
        to = today,
        routines = listOf(HabitRoutine(1, "Morning", listOf(Habit(1, "Water", List(blank) { HabitDay.None } + List(35 - blank) { HabitDay.Done }, 35 - blank, 35 - blank)))),
        past = emptyList(),
    )

    @Test
    fun `with five weeks of history, the rows end today`() {
        assertEquals(today.minusDays(34), rowStart(habits(0), 35))
        assertEquals(today.minusDays(27), rowStart(habits(0), 28))
    }

    @Test
    fun `with less, they start on its first day`() {
        assertEquals(today.minusDays(4), rowStart(habits(30), 35))
    }

    @Test
    fun `with none, they end today`() {
        assertEquals(today.minusDays(34), rowStart(habits(35), 35))
    }
}
