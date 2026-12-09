package com.rudnam.routine.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rudnam.routine.core.data.repository.ChangeResult
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.data.repository.LocalRoutineRepository
import com.rudnam.routine.core.data.repository.SyncResult
import com.rudnam.routine.core.data.sync.LegacyOutbox
import com.rudnam.routine.core.data.sync.OutboxScheduler
import com.rudnam.routine.core.data.sync.Syncer
import com.rudnam.routine.core.database.RoutineDatabase
import com.rudnam.routine.core.datastore.SessionStore
import com.rudnam.routine.core.model.DaySettings
import com.rudnam.routine.core.model.HabitDay
import com.rudnam.routine.core.model.HabitMove
import com.rudnam.routine.core.network.RoutineNetworkDataSource
import com.rudnam.routine.core.network.model.NetworkDeleteMe
import com.rudnam.routine.core.network.model.NetworkRoutineInput
import com.rudnam.routine.core.network.model.NetworkSettings
import com.rudnam.routine.core.network.model.NetworkSyncChanges
import com.rudnam.routine.core.network.model.NetworkSyncCheck
import com.rudnam.routine.core.network.model.NetworkSyncItem
import com.rudnam.routine.core.network.model.NetworkSyncRequest
import com.rudnam.routine.core.network.model.NetworkSyncResponse
import com.rudnam.routine.core.network.model.NetworkSyncRoutine
import com.rudnam.routine.core.network.model.NetworkSyncSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** The phone works from its own database: offline changes stay, and sync both ways once the server is back. */
@RunWith(RobolectricTestRunner::class)
class OfflineFirstTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    // 28 November 2026, 08:00 in Tokyo (23:00 UTC the day before): the morning routine's time.
    private val clock = Clock.fixed(Instant.parse("2026-11-27T23:00:00Z"), ZoneOffset.UTC)
    private val day = LocalDate.of(2026, 11, 28)
    private val t0 = "2026-11-01T00:00:00Z"

    /** A server: what it has (by uid), its revision, and whether it can be reached. */
    private inner class Server {
        var offline = false
        var rev = 10L
        var routines = mutableMapOf(
            "r-morning" to NetworkSyncRoutine("r-morning", "Morning", "06:00", "09:00", (1..7).toList(), t0, t0),
            "r-evening" to NetworkSyncRoutine("r-evening", "Evening", "20:00", null, (1..7).toList(), t0, t0),
        )
        var items = mutableMapOf(
            "i-bed" to NetworkSyncItem("i-bed", "r-morning", "Make the bed", 0, t0, null, t0),
            "i-water" to NetworkSyncItem("i-water", "r-morning", "Water", 1, t0, null, t0),
            "i-teeth" to NetworkSyncItem("i-teeth", "r-evening", "Brush teeth", 0, t0, null, t0),
        )
        val checks = mutableMapOf<Pair<String, String>, NetworkSyncCheck>()
        val requests = mutableListOf<NetworkSyncRequest>()
        val deleted = mutableListOf<String>()
        /** Runs while a request is out (to change things on the phone meanwhile). */
        var during: (suspend () -> Unit)? = null

        fun answer(req: NetworkSyncRequest): NetworkSyncResponse {
            if (offline) throw IOException("offline")
            requests += req
            val ch = req.changes
            ch.routines.forEach { routines[it.uid] = it }
            ch.items.forEach { items[it.uid] = it }
            ch.checks.forEach { checks[it.itemUid to it.day] = it }
            // As the server does for a phone that keeps archived routines: archived, and sent so.
            assertTrue(req.keepsArchived)
            ch.deletedRoutines.forEach { uid -> routines[uid]?.let { routines[uid] = it.copy(archivedAt = "2026-11-27T23:00:00Z") } }
            if (ch != NetworkSyncChanges()) rev++
            // Simple: everything, every time (the phone must cope with that too).
            return NetworkSyncResponse(
                rev = rev,
                full = req.since == null,
                changes = NetworkSyncChanges(
                    routines = routines.values.toList(),
                    items = items.values.filter { it.routineUid in routines }.toList(),
                    checks = checks.values.toList(),
                    settings = NetworkSyncSettings("Asia/Tokyo", "04:00", "2026-11-01", t0),
                    deletedRoutines = if (req.since == null) emptyList() else deleted.toList(),
                ),
            )
        }
    }

    private val server = Server()
    private var scheduled = 0
    private val token = MutableStateFlow<String?>("token")

    private val network = object : RoutineNetworkDataSource {
        override suspend fun sync(request: NetworkSyncRequest): NetworkSyncResponse {
            server.during?.let { server.during = null; it() }
            return server.answer(request)
        }
        override suspend fun today(day: String?) = error("unexpected")
        override suspend fun check(itemId: Long, day: String, done: Boolean) = error("unexpected")
        override suspend fun setOff(routineId: Long, day: String, off: Boolean) = error("unexpected")
        override suspend fun authOptions() = error("unexpected")
        override suspend fun login(email: String, password: String) = error("unexpected")
        override suspend fun signup(email: String, password: String) = error("unexpected")
        override suspend fun startDemo(zone: String) = error("unexpected")
        override suspend fun appToken(code: String, verifier: String) = error("unexpected")
        override suspend fun forgotPassword(email: String) = error("unexpected")
        override suspend fun resendConfirmation() = error("unexpected")
        override suspend fun me() = error("unexpected")
        override suspend fun logout() = error("unexpected")
        override suspend fun deleteMe(body: NetworkDeleteMe) = error("unexpected")
        override suspend fun routines() = error("unexpected")
        override suspend fun createRoutine(input: NetworkRoutineInput) = error("unexpected")
        override suspend fun updateRoutine(id: Long, input: NetworkRoutineInput) = error("unexpected")
        override suspend fun connections() = error("unexpected")
        override suspend fun disconnect(id: Long) = error("unexpected")
        override suspend fun deleteRoutine(id: Long) = error("unexpected")
        override suspend fun addItem(routineId: Long, name: String) = error("unexpected")
        override suspend fun reorderItems(routineId: Long, itemIds: List<Long>) = error("unexpected")
        override suspend fun renameItem(id: Long, name: String) = error("unexpected")
        override suspend fun removeItem(id: Long) = error("unexpected")
        override suspend fun settings() = error("unexpected")
        override suspend fun updateSettings(settings: NetworkSettings) = error("unexpected")
    }

    private val session = object : SessionStore {
        override val token = this@OfflineFirstTest.token
        override fun currentToken() = token.value
        override fun save(token: String) { this.token.value = token }
        override fun clear() { token.value = null }
        override fun keepGoogleVerifier(verifier: String) = Unit
        override fun takeGoogleVerifier(): String? = null
    }

    private lateinit var db: RoutineDatabase
    private lateinit var repo: LocalRoutineRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, RoutineDatabase::class.java).allowMainThreadQueries().build()
        val legacy = LegacyOutbox(context, Json)
        val scheduler = object : OutboxScheduler {
            override fun schedule() { scheduled++ }
        }
        val io = UnconfinedTestDispatcher()
        repo = LocalRoutineRepository(db, Syncer(db, network, session, legacy), scheduler, legacy, clock, io, TestScope(io))
    }

    @After
    fun tearDown() = db.close()

    private fun item(name: String) = repo.today.value!!.routines.flatMap { it.items }.first { it.name == name }

    @Test
    fun `the first sync brings the routines, and today is worked out on the phone`() = runTest {
        assertNull(repo.today.value)
        val t = (repo.refresh() as Fetched.Done).value
        assertEquals(day, t.day)
        assertEquals(listOf("Morning", "Evening"), t.routines.map { it.name })
        assertEquals("Morning", t.current?.name)
        assertNull(server.requests.first().since)
    }

    @Test
    fun `everything works offline, and goes to the server once it's back`() = runTest {
        repo.refresh()
        server.offline = true

        assertEquals(ChangeResult.Saved, repo.setDone(day, item("Water").id, true))
        assertTrue(item("Water").done)
        assertEquals(ChangeResult.Saved, repo.createRoutine("Lunch", LocalTime.of(12, 0), null, listOf("Walk", "Eat")))
        val morning = repo.today.value!!.routines.first { it.name == "Morning" }
        assertEquals(ChangeResult.Saved, repo.renameItem(item("Make the bed").id, "Bed"))
        assertEquals(ChangeResult.Saved, repo.setOff(day, morning.id, true))
        assertTrue(scheduled > 0)
        // The history and other pages work from the phone too.
        val history = (repo.history(7) as Fetched.Done).value
        assertEquals(HabitDay.Done, history.routines.first { it.name == "Morning" }.habits.first { it.name == "Water" }.days.last())
        assertEquals(SyncResult.Offline, repo.sendPending())
        assertTrue(item("Water").done) // a failed sync undoes nothing

        server.offline = false
        assertEquals(SyncResult.Done, repo.sendPending())
        val lunch = server.routines.values.single { it.name == "Lunch" }
        assertEquals(setOf("Walk", "Eat"), server.items.values.filter { it.routineUid == lunch.uid }.map { it.name }.toSet())
        assertEquals("Bed", server.items.getValue("i-bed").name)
        assertTrue(server.checks.getValue("i-water" to day.toString()).done)
        // Sent once: the next sync has nothing to send.
        repo.sendPending()
        assertEquals(NetworkSyncChanges(), server.requests.last().changes)
    }

    @Test
    fun `changes made on the website arrive, but don't undo one made here that isn't sent yet`() = runTest {
        repo.refresh()
        server.items["i-water"] = server.items.getValue("i-water").copy(name = "Glass of water", changedAt = "2026-11-27T22:00:00Z")
        server.checks["i-teeth" to day.toString()] = NetworkSyncCheck("i-teeth", day.toString(), true, "2026-11-27T22:00:00Z")
        server.routines.remove("r-evening")
        server.deleted += "r-evening"
        // A tick made while the sync's request is out.
        server.during = { repo.setDone(day, item("Make the bed").id, true) }
        repo.sendPending()

        assertTrue(repo.today.value!!.routines.none { it.name == "Evening" })
        assertEquals("Glass of water", item("Glass of water").name)
        assertTrue(item("Make the bed").done)
        // …and it went to the server with the sync after.
        assertTrue(server.checks.getValue("i-bed" to day.toString()).done)
    }

    @Test
    fun `a habit's whole history works from the phone, with its move`() = runTest {
        // Moved from the morning to the evening on 20 November (07:00 in Tokyo), ticked on the 10th.
        val moved = "2026-11-19T22:00:00Z"
        server.items["i-water"] = server.items.getValue("i-water").copy(archivedAt = moved)
        server.items["i-water2"] = NetworkSyncItem("i-water2", "r-evening", "Water", 1, moved, null, moved, followsUid = "i-water")
        server.checks["i-water" to "2026-11-10"] = NetworkSyncCheck("i-water", "2026-11-10", true, t0)
        repo.refresh()

        val h = (repo.habit(item("Water").id) as Fetched.Done).value
        assertEquals("Evening", h.routine)
        assertEquals(LocalDate.of(2026, 11, 1), h.from)
        assertEquals(day, h.to)
        assertEquals(28, h.days.size)
        assertEquals(HabitDay.Done, h.days[9])
        assertEquals(listOf(HabitMove(LocalDate.of(2026, 11, 20), "Morning", "Evening")), h.moves)
        assertTrue(repo.habit(999_999) is Fetched.Failed)
    }

    @Test
    fun `a routine deleted here is deleted on the server`() = runTest {
        repo.refresh()
        val evening = repo.today.value!!.routines.first { it.name == "Evening" }
        server.offline = true
        repo.deleteRoutine(evening.id)
        assertTrue(repo.today.value!!.routines.none { it.name == "Evening" })
        server.offline = false
        repo.sendPending()
        assertTrue(server.routines.getValue("r-evening").archivedAt != null)
        assertTrue(repo.today.value!!.routines.none { it.name == "Evening" })
        // Its items stay in History, as past habits.
        val history = (repo.history(7) as Fetched.Done).value
        assertTrue(history.routines.none { it.name == "Evening" })
        assertEquals(listOf("Brush teeth"), history.past.map { it.name })
    }

    @Test
    fun `what isn't valid is refused here, as the server would`() = runTest {
        repo.refresh()
        assertTrue(repo.createRoutine(" ", LocalTime.NOON, null) is ChangeResult.Refused)
        assertTrue(repo.createRoutine("Lunch", LocalTime.NOON, null, weekdays = emptySet()) is ChangeResult.Refused)
        assertTrue(repo.updateSettings(DaySettings("Nowhere/Never", LocalTime.of(4, 0))) is ChangeResult.Refused)
        assertTrue(repo.setDone(day, 999, true) is ChangeResult.Refused)
    }

    @Test
    fun `a server restored from a backup gets the phone's routines again`() = runTest {
        repo.refresh()
        server.rev = 3 // behind what the phone saw
        repo.sendPending()
        assertNull(server.requests.last().since)
        assertTrue(server.requests.dropLast(1).last().since != null)
        assertEquals(2, server.requests.last().changes.routines.size)
    }

    @Test
    fun `signing out forgets everything`() = runTest {
        repo.refresh()
        server.offline = true
        repo.setDone(day, item("Water").id, true)
        runBlocking { repo.forget() }
        assertNull(repo.today.value)
        assertTrue(repo.routines() is Fetched.Offline)
    }
}
