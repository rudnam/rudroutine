package com.rudnam.routine.core.data.sync

import android.content.Context
import androidx.core.content.edit
import androidx.room.withTransaction
import com.rudnam.routine.core.data.local.clock
import com.rudnam.routine.core.data.local.minutes
import com.rudnam.routine.core.data.local.weekdayMask
import com.rudnam.routine.core.data.local.weekdaySet
import com.rudnam.routine.core.data.repository.SyncResult
import com.rudnam.routine.core.database.RoutineDatabase
import com.rudnam.routine.core.database.model.CheckEntity
import com.rudnam.routine.core.database.model.DayOffEntity
import com.rudnam.routine.core.database.model.ItemEntity
import com.rudnam.routine.core.database.model.RoutineEntity
import com.rudnam.routine.core.database.model.SettingsEntity
import com.rudnam.routine.core.database.model.SyncStateEntity
import com.rudnam.routine.core.database.model.WeekdayChangeEntity
import com.rudnam.routine.core.datastore.SessionStore
import com.rudnam.routine.core.network.ApiException
import com.rudnam.routine.core.network.RoutineNetworkDataSource
import com.rudnam.routine.core.network.SignedOutException
import com.rudnam.routine.core.network.model.NetworkSyncChanges
import com.rudnam.routine.core.network.model.NetworkSyncCheck
import com.rudnam.routine.core.network.model.NetworkSyncDayOff
import com.rudnam.routine.core.network.model.NetworkSyncItem
import com.rudnam.routine.core.network.model.NetworkSyncRequest
import com.rudnam.routine.core.network.model.NetworkSyncResponse
import com.rudnam.routine.core.network.model.NetworkSyncRoutine
import com.rudnam.routine.core.network.model.NetworkSyncSettings
import com.rudnam.routine.core.network.model.asClock
import com.rudnam.routine.core.network.model.clock as parseClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the phone's routines (core:database) in step with the server's, in
 * one request (POST /api/sync): it sends every change the server hasn't had
 * (rows marked dirty, and routines deleted) and gets back what changed there
 * since the last revision it saw. A change made here while that request was
 * out stays: it's still dirty, so what comes back doesn't overwrite it, and
 * it goes with the next sync.
 *
 * Only signed in: without an account, the phone's routines are all there is.
 */
@Singleton
class Syncer @Inject internal constructor(
    private val db: RoutineDatabase,
    private val network: RoutineNetworkDataSource,
    private val session: SessionStore,
    private val legacy: LegacyOutbox,
) {
    private val lock = Mutex()
    private val dao = db.routineDao()

    suspend fun sync(): SyncResult = lock.withLock {
        if (session.currentToken() == null) return@withLock SyncResult.SignedOut
        try {
            legacy.send(network)
            var result = once(dao.rev())
            // Changed meanwhile (a tick while the request was out): those go too.
            repeat(2) { if (result == SyncResult.Done && dao.pendingCount() > 0) result = once(dao.rev()) }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignedOutException) {
            SyncResult.SignedOut
        } catch (e: IOException) {
            SyncResult.Offline
        } catch (e: ApiException) {
            SyncResult.Offline // the server failed or refused: try again later
        } catch (e: kotlinx.serialization.SerializationException) {
            SyncResult.Offline
        }
    }

    private suspend fun once(since: Long?): SyncResult {
        val sent = changes()
        // This app keeps deleted routines (archived) for History: the server sends them so.
        val answer = network.sync(NetworkSyncRequest(since, sent.changes, keepsArchived = true))
        if (since != null && answer.rev < since) {
            // The server is behind what the phone saw (restored from a backup):
            // what's here is sent again and everything comes back.
            db.withTransaction { markAllDirty() }
            return once(null)
        }
        db.withTransaction {
            sent.done()
            apply(answer)
            dao.setSyncState(SyncStateEntity(rev = answer.rev))
        }
        return SyncResult.Done
    }

    /** What's to send, and how to mark it sent. */
    private class Outgoing(val changes: NetworkSyncChanges, val done: suspend () -> Unit)

    private suspend fun changes(): Outgoing = db.withTransaction {
        val routines = dao.allRoutines()
        val routineUid = routines.associate { it.id to it.uid }
        val items = dao.items()
        val itemUid = items.associate { it.id to it.uid }
        val dirtyRoutines = routines.filter { it.dirty }
        val dirtyItems = items.filter { it.dirty }
        val checks = dao.dirtyChecks()
        val daysOff = dao.dirtyDaysOff()
        val settings = dao.dirtySettings()
        val deleted = dao.deleted()
        val changes = NetworkSyncChanges(
            routines = dirtyRoutines.map {
                NetworkSyncRoutine(it.uid, it.name, clock(it.startsAt).asClock(), it.nudgeAt?.let { n -> clock(n).asClock() }, weekdaySet(it.weekdays).sorted(), time(it.createdAt), time(it.changedAt))
            },
            items = dirtyItems.mapNotNull { i ->
                val r = routineUid[i.routineId] ?: return@mapNotNull null
                NetworkSyncItem(i.uid, r, i.name, i.position, time(i.createdAt), i.archivedAt?.let(::time), time(i.changedAt))
            },
            checks = checks.mapNotNull { c -> itemUid[c.itemId]?.let { NetworkSyncCheck(it, c.day, c.done, time(c.changedAt)) } },
            daysOff = daysOff.mapNotNull { d -> routineUid[d.routineId]?.let { NetworkSyncDayOff(it, d.day, d.off, time(d.changedAt)) } },
            deletedRoutines = deleted.map { it.uid },
            settings = settings?.let { NetworkSyncSettings(it.timeZone, clock(it.dayStartsAt).asClock(), null, time(it.changedAt)) },
        )
        Outgoing(changes) {
            dirtyRoutines.forEach { dao.sentRoutine(it.id, it.changedAt) }
            dirtyItems.forEach { dao.sentItem(it.id, it.changedAt) }
            checks.forEach { dao.sentCheck(it.itemId, it.day, it.changedAt) }
            daysOff.forEach { dao.sentDayOff(it.routineId, it.day, it.changedAt) }
            settings?.let { dao.sentSettings(it.changedAt) }
            deleted.forEach { dao.sentDeleted(it.uid) }
        }
    }

    /** Takes in what the server sent, except where there's a change here it hasn't had yet. */
    private suspend fun apply(answer: NetworkSyncResponse) {
        val ch = answer.changes
        val pendingDeletes = dao.deleted().map { it.uid }.toSet()
        ch.settings?.let { s ->
            val here = dao.settings()
            if (here == null || !here.dirty) {
                dao.upsertSettings(
                    SettingsEntity(
                        timeZone = s.timeZone,
                        dayStartsAt = minutes(parseClock(s.dayStartsAt)),
                        since = s.since ?: here?.since ?: "",
                        changedAt = millis(s.changedAt),
                        dirty = false,
                    ),
                )
            }
        }
        ch.deletedRoutines.forEach { dao.deleteRoutineByUid(it) }
        for (r in ch.routines) {
            if (r.uid in pendingDeletes) continue
            val here = dao.routineByUid(r.uid)
            if (here?.dirty == true) continue
            dao.upsertRoutine(
                RoutineEntity(
                    id = here?.id ?: 0,
                    uid = r.uid,
                    name = r.name,
                    startsAt = minutes(parseClock(r.startsAt)),
                    nudgeAt = r.nudgeAt?.let { minutes(parseClock(it)) },
                    weekdays = weekdayMask(r.weekdays.toSet()).takeIf { it != 0 } ?: 0x7f,
                    createdAt = millis(r.createdAt),
                    changedAt = millis(r.changedAt),
                    dirty = false,
                    archivedAt = r.archivedAt?.let(::millis),
                ),
            )
        }
        for (i in ch.items) {
            val routine = dao.routineByUid(i.routineUid) ?: continue
            val here = dao.itemByUid(i.uid)
            if (here?.dirty == true) continue
            dao.upsertItem(
                ItemEntity(
                    id = here?.id ?: 0,
                    uid = i.uid,
                    routineId = routine.id,
                    name = i.name,
                    position = i.position,
                    createdAt = millis(i.createdAt),
                    archivedAt = i.archivedAt?.let(::millis),
                    changedAt = millis(i.changedAt),
                    dirty = false,
                    followsUid = i.followsUid ?: here?.followsUid,
                ),
            )
        }
        for (c in ch.checks) {
            val item = dao.itemByUid(c.itemUid) ?: continue
            if (dao.check(item.id, c.day)?.dirty == true) continue
            dao.upsertCheck(CheckEntity(item.id, c.day, c.done, millis(c.changedAt), dirty = false))
        }
        for (w in ch.weekdayChanges) {
            val routine = dao.routineByUid(w.routineUid) ?: continue
            val mask = weekdayMask(w.weekdays.toSet()).takeIf { it != 0 } ?: 0x7f
            dao.upsertWeekdayChange(WeekdayChangeEntity(routine.id, w.day, mask))
        }
        for (d in ch.daysOff) {
            val routine = dao.routineByUid(d.routineUid) ?: continue
            if (dao.dayOff(routine.id, d.day)?.dirty == true) continue
            dao.upsertDayOff(DayOffEntity(routine.id, d.day, d.off, millis(d.changedAt), dirty = false))
        }
        if (answer.full) dropWhatTheServerHasNot(ch)
    }

    /** After a full sync: what the server didn't send, and isn't waiting to go to it, is gone there. */
    private suspend fun dropWhatTheServerHasNot(ch: NetworkSyncChanges) {
        val routines = ch.routines.map { it.uid }.toSet()
        val items = ch.items.map { it.uid }.toSet()
        dao.allRoutines().filter { !it.dirty && it.uid !in routines }.forEach { dao.deleteRoutine(it.id) }
        val all = dao.items()
        val byId = all.associateBy { it.id }
        all.filter { !it.dirty && it.uid !in items }.forEach { dao.upsertItem(it.copy(archivedAt = it.archivedAt ?: it.changedAt)) }
        val done = ch.checks.filter { it.done }.map { it.itemUid to it.day }.toSet()
        val off = ch.daysOff.filter { it.off }.map { it.routineUid to it.day }.toSet()
        val routineUid = dao.allRoutines().associate { it.id to it.uid }
        for (c in dao.checks("0000-01-01", "9999-12-31")) {
            val uid = byId[c.itemId]?.uid ?: continue
            if (!c.dirty && c.done && (uid to c.day) !in done) dao.upsertCheck(c.copy(done = false))
        }
        for (d in dao.daysOff("0000-01-01", "9999-12-31")) {
            val uid = routineUid[d.routineId] ?: continue
            if (!d.dirty && d.off && (uid to d.day) !in off) dao.upsertDayOff(d.copy(off = false))
        }
    }

    /** Everything here goes to the server again (it lost what it had). */
    private suspend fun markAllDirty() {
        dao.allRoutines().forEach { dao.upsertRoutine(it.copy(dirty = true)) }
        dao.items().forEach { dao.upsertItem(it.copy(dirty = true)) }
        dao.checks("0000-01-01", "9999-12-31").forEach { dao.upsertCheck(it.copy(dirty = true)) }
        dao.daysOff("0000-01-01", "9999-12-31").forEach { dao.upsertDayOff(it.copy(dirty = true)) }
        dao.settings()?.let { dao.upsertSettings(it.copy(dirty = true)) }
        dao.setSyncState(SyncStateEntity(rev = null))
    }

    private fun time(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    private fun millis(s: String): Long = OffsetDateTime.parse(s).toInstant().toEpochMilli()
}

/**
 * The outbox of app versions before the phone kept its own routines: ticks
 * and "not today"s made offline, by the server's IDs. Sent once by the old
 * routes, before the first sync, so an update doesn't lose them.
 */
@Singleton
class LegacyOutbox @Inject internal constructor(@ApplicationContext context: Context, private val json: Json) {
    private val prefs = context.getSharedPreferences("outbox", Context.MODE_PRIVATE)
    private val old = context.getSharedPreferences("today", Context.MODE_PRIVATE)

    @Serializable
    internal data class PendingChange(val kind: Kind, val id: Long, val day: String, val on: Boolean) {
        enum class Kind { Check, Off }
    }

    internal suspend fun send(network: RoutineNetworkDataSource) {
        old.edit { clear() } // the kept today: the database has it now
        val list = prefs.getString(KEY, null)?.let {
            runCatching { json.decodeFromString(ListSerializer(PendingChange.serializer()), it) }.getOrNull()
        } ?: return
        for (c in list) {
            try {
                when (c.kind) {
                    PendingChange.Kind.Check -> network.check(c.id, c.day, c.on)
                    PendingChange.Kind.Off -> network.setOff(c.id, c.day, c.on)
                }
            } catch (e: ApiException) {
                if (e.status !in 400..499) throw e // a refusal can never succeed: dropped
            }
        }
        prefs.edit { remove(KEY) }
    }

    fun clear() {
        prefs.edit { remove(KEY) }
        old.edit { clear() }
    }

    private companion object {
        const val KEY = "pending"
    }
}
