package com.rudnam.routine.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class TodayTest {
    private val day = LocalDate.of(2026, 11, 28)
    private val today = Today(
        day = day,
        currentRoutineId = 1,
        routines = listOf(
            DayRoutine(1, "Morning", LocalTime.of(4, 0), LocalTime.of(7, 0), false, listOf(DayItem(11, "Toilet", true))),
            DayRoutine(2, "Evening", LocalTime.of(15, 0), LocalTime.of(21, 30), true, listOf(DayItem(21, "Shower", false))),
        ),
    )

    private fun at(d: LocalDate, h: Int, m: Int = 0) = LocalDateTime.of(d, LocalTime.of(h, m))

    @Test
    fun `the day starts at four, so half past midnight is still the evening before`() {
        assertEquals(day, today.dayAt(at(day, 6)))
        assertEquals(day, today.dayAt(at(day.plusDays(1), 0, 30)))
        assertEquals(day, today.dayAt(at(day.plusDays(1), 3, 59)))
        assertEquals(day.plusDays(1), today.dayAt(at(day.plusDays(1), 4)))
    }

    @Test
    fun `the current routine is the last to have started`() {
        assertEquals(1L, today.currentAt(at(day, 6))?.id)
        assertEquals(1L, today.currentAt(at(day, 14, 59))?.id)
        assertEquals(2L, today.currentAt(at(day, 15))?.id)
        assertEquals(2L, today.currentAt(at(day.plusDays(1), 1))?.id)
    }

    @Test
    fun `a new day starts with nothing ticked or set aside`() {
        assertSame(today, today.asOf(at(day, 22)))
        val next = today.asOf(at(day.plusDays(1), 6))
        assertEquals(day.plusDays(1), next.day)
        assertFalse(next.routines.any { r -> r.off || r.items.any { it.done } })
    }

    @Test
    fun `a new day brings in the routines on its day of the week and rests the others`() {
        // 2026-11-28 is a Saturday (6); the gym is on Sundays only, and the evening not on Sundays.
        val saturday = today.copy(
            routines = today.routines.map { if (it.id == 2L) it.copy(weekdays = (1..6).toSet()) else it },
            resting = listOf(Routine(3, "Gym", LocalTime.of(10, 0), LocalTime.of(11, 0), listOf(Item(31, "Shoes")), setOf(7))),
        )
        val sunday = saturday.asOf(at(day.plusDays(1), 6))
        assertEquals(listOf(1L, 3L), sunday.routines.map { it.id })
        assertEquals(listOf(2L), sunday.resting.map { it.id })
        assertFalse(sunday.routines.any { r -> r.items.any { it.done } })
    }
}
