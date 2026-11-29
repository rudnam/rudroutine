package com.rudnam.routine.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.ServerRoutineRepository
import com.rudnam.routine.core.data.repository.SyncResult
import com.rudnam.routine.core.data.sync.Outbox
import com.rudnam.routine.core.data.sync.OutboxScheduler
import com.rudnam.routine.core.network.ApiException
import com.rudnam.routine.core.network.RoutineNetworkDataSource
import com.rudnam.routine.core.network.model.NetworkDayItem
import com.rudnam.routine.core.network.model.NetworkDayRoutine
import com.rudnam.routine.core.network.model.NetworkToday
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class OutboxTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val json = Json { ignoreUnknownKeys = true }
    private val day = LocalDate.of(2026, 11, 28)

    /** A server that can be "unreachable", and keeps what it's been sent. */
    private var offline = false
    private var refuse = false
    private val serverDone = mutableSetOf<Long>()
    private var scheduled = 0

    private fun serverToday() = NetworkToday(
        day = day.toString(),
        currentRoutineId = 1,
        routines = listOf(
            NetworkDayRoutine(1, "Morning", "04:00", "07:00", items = listOf(11L, 12L, 13L).map { NetworkDayItem(it, "item $it", it in serverDone) }),
        ),
    )

    // Only the calls the outbox makes are answered; anything else fails the test.
    private val network = object : RoutineNetworkDataSource {
        private fun reach() {
            if (offline) throw IOException("offline")
        }

        override suspend fun today(day: String?): NetworkToday {
            reach()
            return serverToday()
        }

        override suspend fun check(itemId: Long, day: String, done: Boolean) {
            reach()
            if (refuse) throw ApiException(404, "no such item")
            if (done) serverDone += itemId else serverDone -= itemId
        }

        override suspend fun setOff(routineId: Long, day: String, off: Boolean) = reach()
        override suspend fun authOptions() = error("unexpected")
        override suspend fun login(email: String, password: String) = error("unexpected")
        override suspend fun signup(email: String, password: String) = error("unexpected")
        override suspend fun startDemo(zone: String) = error("unexpected")
        override suspend fun appToken(code: String, verifier: String) = error("unexpected")
        override suspend fun forgotPassword(email: String) = error("unexpected")
        override suspend fun resendConfirmation() = error("unexpected")
        override suspend fun me() = error("unexpected")
        override suspend fun logout() = error("unexpected")
        override suspend fun deleteMe(body: com.rudnam.routine.core.network.model.NetworkDeleteMe) = error("unexpected")
        override suspend fun history(days: Int) = error("unexpected")
        override suspend fun routines() = error("unexpected")
        override suspend fun createRoutine(input: com.rudnam.routine.core.network.model.NetworkRoutineInput) = error("unexpected")
        override suspend fun updateRoutine(id: Long, input: com.rudnam.routine.core.network.model.NetworkRoutineInput) = error("unexpected")
        override suspend fun connections() = error("unexpected")
        override suspend fun disconnect(id: Long) = error("unexpected")
        override suspend fun deleteRoutine(id: Long) = error("unexpected")
        override suspend fun addItem(routineId: Long, name: String) = error("unexpected")
        override suspend fun reorderItems(routineId: Long, itemIds: List<Long>) = error("unexpected")
        override suspend fun renameItem(id: Long, name: String) = error("unexpected")
        override suspend fun removeItem(id: Long) = error("unexpected")
        override suspend fun settings() = error("unexpected")
        override suspend fun updateSettings(settings: com.rudnam.routine.core.network.model.NetworkSettings) = error("unexpected")
    }

    private lateinit var outbox: Outbox
    private lateinit var repo: ServerRoutineRepository

    @Before
    fun setUp() {
        context.getSharedPreferences("outbox", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("today", Context.MODE_PRIVATE).edit().clear().commit()
        outbox = Outbox(context, json)
        val scheduler = object : OutboxScheduler {
            override fun schedule() {
                scheduled++
            }
        }
        repo = ServerRoutineRepository(context, network, json, outbox, scheduler, UnconfinedTestDispatcher())
    }

    private fun shownDone(id: Long) = repo.today.value!!.routines[0].items.first { it.id == id }.done

    @Test
    fun `a tick made offline stays, survives a fetch, and is sent when the server is back`() = runTest {
        assertTrue(repo.refresh() is Fetched.Done)
        offline = true
        assertEquals(ChangeResult.Saved, repo.setDone(day, 12, true))
        assertTrue(shownDone(12))
        assertEquals(1, outbox.all().size)
        assertTrue(scheduled > 0)

        // Back online: the next fetch sends it first, so the server has it too.
        offline = false
        repo.refresh()
        assertTrue(shownDone(12))
        assertTrue(12L in serverDone)
        assertTrue(outbox.all().isEmpty())
    }

    @Test
    fun `a fetch while a tick is still waiting doesn't undo it`() = runTest {
        repo.refresh()
        offline = true
        repo.setDone(day, 13, true)
        // The worker hasn't run yet, and the server is reachable for the fetch only after sending fails.
        val pendingBefore = outbox.all().size
        assertEquals(1, pendingBefore)
        assertEquals(SyncResult.Offline, repo.sendPending())
        assertTrue(shownDone(13))
    }

    @Test
    fun `only the latest change to an item is sent`() = runTest {
        repo.refresh()
        offline = true
        repo.setDone(day, 11, true)
        repo.setDone(day, 11, false)
        repo.setDone(day, 11, true)
        assertEquals(1, outbox.all().size)
        offline = false
        assertEquals(SyncResult.Done, repo.sendPending())
        assertTrue(11L in serverDone)
    }

    @Test
    fun `a tick the server refuses is taken back`() = runTest {
        repo.refresh()
        refuse = true
        val result = repo.setDone(day, 12, true)
        assertTrue(result is ChangeResult.Refused)
        assertFalse(shownDone(12))
        assertTrue(outbox.all().isEmpty())
    }

    @Test
    fun `signing out forgets what was waiting`() = runTest {
        repo.refresh()
        offline = true
        repo.setDone(day, 12, true)
        repo.forget()
        assertTrue(outbox.all().isEmpty())
    }
}
