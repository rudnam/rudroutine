package com.rudnam.routine.core.testing

import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.data.repository.SyncResult
import com.rudnam.routine.core.model.DayItem
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.Habit
import com.rudnam.routine.core.model.HabitDay
import com.rudnam.routine.core.model.HabitHistory
import com.rudnam.routine.core.model.HabitMove
import com.rudnam.routine.core.model.HabitRoutine
import com.rudnam.routine.core.model.Habits
import com.rudnam.routine.core.model.Item
import com.rudnam.routine.core.model.PastHabit
import com.rudnam.routine.core.model.Routine
import com.rudnam.routine.core.model.Today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.LocalDate
import java.time.LocalTime

/** Runs Dispatchers.Main on a test dispatcher, so ViewModels' coroutines run in tests. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** The routines a new user starts with, on 28 November 2026, with two morning items ticked. */
object Sample {
    val day: LocalDate = LocalDate.of(2026, 11, 28)

    val routines = listOf(
        Routine(
            1, "Morning", LocalTime.of(4, 0), LocalTime.of(7, 0),
            listOf(Item(11, "Toilet"), Item(12, "Weigh in"), Item(13, "Stretch"), Item(14, "Tidy up a bit"), Item(15, "Wash face")),
        ),
        Routine(2, "Evening", LocalTime.of(15, 0), LocalTime.of(21, 30), listOf(Item(21, "Shower"), Item(22, "Brush teeth"))),
    )

    val today = Today(
        day = day,
        currentRoutineId = 1,
        routines = routines.map { r ->
            DayRoutine(r.id, r.name, r.startsAt, r.nudgeAt, off = false, items = r.items.map { DayItem(it.id, it.name, done = it.id in setOf(11L, 12L)) })
        },
    )

    /**
     * Five weeks of habits: most done most days, stretching often skipped, one
     * added a week and a half ago, and two taken out (one when its routine went).
     */
    val history: Habits = run {
        val from = day.minusDays(34)
        fun habit(id: Long, name: String, since: Int, rate: Int, doneToday: Boolean): Habit {
            val days = (0..34).map { i ->
                val back = 34 - i
                when {
                    back > since -> HabitDay.None
                    back == 0 -> if (doneToday) HabitDay.Done else HabitDay.Today
                    back == 20 -> HabitDay.None // set aside
                    (i * 7 + id.toInt() * 3) % 10 < rate -> HabitDay.Done
                    else -> HabitDay.Missed
                }
            }
            return Habit(id, name, days, days.count { it == HabitDay.Done }, days.count { it == HabitDay.Done || it == HabitDay.Missed })
        }
        Habits(
            from = from,
            to = day,
            routines = listOf(
                HabitRoutine(
                    1, "Morning",
                    listOf(
                        habit(11, "Toilet", 34, 9, true),
                        habit(12, "Weigh in", 34, 8, true),
                        habit(13, "Stretch", 34, 4, false),
                        habit(14, "Tidy up a bit", 10, 7, false),
                    ),
                ),
                HabitRoutine(2, "Evening", listOf(habit(21, "Shower", 34, 9, false), habit(22, "Brush teeth", 34, 8, false))),
            ),
            past = listOf(
                PastHabit(15, "Cold shower", "Morning", day.minusDays(13), day.minusDays(8), 6),
                PastHabit(31, "Meditate for 10 minutes", "Reading", day.minusDays(64), day.minusDays(37), 28),
            ),
        )
    }

    /** Weigh in's whole history: three months, more often done lately, moved from the evening a month ago. */
    val habit: HabitHistory = run {
        val from = day.minusDays(78)
        val days = (0..78).map { i ->
            val back = 78 - i
            val rate = if (back > 40) 5 else 8
            when {
                back == 0 -> HabitDay.Today
                back == 20 -> HabitDay.None // set aside
                (i * 7 + 3) % 10 < rate -> HabitDay.Done
                else -> HabitDay.Missed
            }
        }
        HabitHistory(12, "Weigh in", "Morning", from, day, days, listOf(HabitMove(day.minusDays(30), "Evening", "Morning")))
    }
}

/** A repository with no server: it answers from [Sample] and remembers changes. */
class FakeRoutineRepository(start: Today? = Sample.today) : RoutineRepository {
    private val _today = MutableStateFlow(start)
    override val today: StateFlow<Today?> = _today

    /** What the next change answers; Saved by default. */
    var nextResult: ChangeResult = ChangeResult.Saved

    var routineList: List<Routine> = Sample.routines

    override suspend fun refresh(): Fetched<Today> = _today.value?.let { Fetched.Done(it) } ?: Fetched.Offline

    override var lastHistory: Habits? = null
    override var lastRoutines: List<Routine>? = null
    override var lastSettings: DaySettings? = null
    private val pastDays = mutableMapOf<LocalDate, Today>()

    override fun lastDay(day: LocalDate): Today? = pastDays[day]

    override suspend fun day(day: LocalDate): Fetched<Today> {
        val t = (_today.value ?: Sample.today).copy(day = day, routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { it.copy(done = false) }) })
        pastDays[day] = t
        return Fetched.Done(t)
    }

    override suspend fun setDone(day: LocalDate, itemId: Long, done: Boolean): ChangeResult {
        if (nextResult == ChangeResult.Saved) {
            _today.value = _today.value?.let { t -> t.copy(routines = t.routines.map { r -> r.copy(items = r.items.map { if (it.id == itemId) it.copy(done = done) else it }) }) }
        }
        return nextResult
    }

    override suspend fun setOff(day: LocalDate, routineId: Long, off: Boolean): ChangeResult {
        if (nextResult == ChangeResult.Saved) {
            _today.value = _today.value?.let { t -> t.copy(routines = t.routines.map { if (it.id == routineId) it.copy(off = off) else it }) }
        }
        return nextResult
    }

    override suspend fun sendPending() = SyncResult.Done

    override suspend fun history(days: Int): Fetched<Habits> = Fetched.Done(Sample.history.also { lastHistory = it })

    override suspend fun habit(id: Long): Fetched<HabitHistory> = if (id == Sample.habit.id) Fetched.Done(Sample.habit) else Fetched.Failed("no such habit")

    override suspend fun routines(): Fetched<List<Routine>> = Fetched.Done(routineList.also { lastRoutines = it })

    override suspend fun createRoutine(name: String, startsAt: LocalTime, nudgeAt: LocalTime?, items: List<String>, weekdays: Set<Int>): ChangeResult {
        val id = (routineList.maxOfOrNull { it.id } ?: 0) + 1
        val made = items.mapIndexed { i, n -> Item(id * 1000 + i, n) }
        routineList = routineList + Routine(id, name, startsAt, nudgeAt, made, weekdays)
        return nextResult
    }

    override suspend fun updateRoutine(id: Long, name: String, startsAt: LocalTime, nudgeAt: LocalTime?, weekdays: Set<Int>): ChangeResult {
        routineList = routineList.map { if (it.id == id) it.copy(name = name, startsAt = startsAt, nudgeAt = nudgeAt, weekdays = weekdays) else it }
        return nextResult
    }

    override suspend fun deleteRoutine(id: Long): ChangeResult {
        routineList = routineList.filter { it.id != id }
        return nextResult
    }

    override suspend fun addItem(routineId: Long, name: String): ChangeResult {
        routineList = routineList.map { r -> if (r.id == routineId) r.copy(items = r.items + Item(routineId * 100 + r.items.size, name)) else r }
        return nextResult
    }

    override suspend fun reorderItems(routineId: Long, itemIds: List<Long>): ChangeResult {
        routineList = routineList.map { r -> if (r.id == routineId) r.copy(items = itemIds.mapNotNull { id -> r.items.firstOrNull { it.id == id } }) else r }
        return nextResult
    }

    override suspend fun renameItem(id: Long, name: String): ChangeResult {
        routineList = routineList.map { r -> r.copy(items = r.items.map { if (it.id == id) it.copy(name = name) else it }) }
        return nextResult
    }

    override suspend fun removeItem(id: Long): ChangeResult {
        routineList = routineList.map { r -> r.copy(items = r.items.filter { it.id != id }) }
        return nextResult
    }

    override suspend fun settings(): Fetched<DaySettings> = Fetched.Done(DaySettings("Asia/Tokyo", LocalTime.of(4, 0)).also { lastSettings = it })

    override suspend fun updateSettings(settings: DaySettings): ChangeResult = nextResult

    override fun forget() {
        _today.value = null
    }
}
