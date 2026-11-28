package com.rudnam.routine.core.data.sync

import android.content.Context
import androidx.core.content.edit
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.data.repository.SyncResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A change made on the phone that the server hasn't had yet: an item ticked
 * or unticked, or a routine set aside or taken back, on a day. Both set a
 * state, so sending one twice does no harm, and only the latest change to
 * the same item (or routine) on the same day matters.
 */
@Serializable
data class PendingChange(
    val kind: Kind,
    /** The item's ID for a tick, the routine's for "not today". */
    val id: Long,
    /** YYYY-MM-DD. */
    val day: String,
    /** Done, or set aside. */
    val on: Boolean,
) {
    enum class Kind { Check, Off }

    val key: String get() = "$kind:$id:$day"
}

/**
 * The outbox: changes kept on the phone, oldest first, until the server has
 * them. In the app's own preferences, so they survive the app being closed
 * or the phone restarting, as RudWallet's outbox does.
 */
@Singleton
class Outbox @Inject constructor(@ApplicationContext context: Context, private val json: Json) {
    private val prefs = context.getSharedPreferences("outbox", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(PendingChange.serializer())

    @Synchronized
    fun all(): List<PendingChange> =
        prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()

    /** Keeps [change], in place of an older one to the same item or routine on the same day. */
    @Synchronized
    fun add(change: PendingChange) = save(all().filter { it.key != change.key } + change)

    /** Takes [change] out, once the server has it (or has refused it) and nothing newer replaced it. */
    @Synchronized
    fun remove(change: PendingChange) = save(all().filter { it != change })

    @Synchronized
    fun clear() = prefs.edit { remove(KEY) }

    private fun save(list: List<PendingChange>) = prefs.edit { putString(KEY, json.encodeToString(serializer, list)) }

    private companion object {
        const val KEY = "pending"
    }
}

/**
 * Sends the outbox once there's a connection, oldest first, and tries again
 * later if it's lost meanwhile. WorkManager runs it even if the app has
 * closed since.
 */
@HiltWorker
class OutboxWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val routines: RoutineRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (routines.sendPending()) {
        SyncResult.Done, SyncResult.SignedOut -> Result.success()
        SyncResult.Offline -> Result.retry()
    }
}

/** Asks for the outbox to be sent. */
interface OutboxScheduler {
    fun schedule()
}

@Singleton
internal class WorkManagerOutboxScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : OutboxScheduler {
    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // One at a time: a send already waiting covers this change too.
        WorkManager.getInstance(context).enqueueUniqueWork("outbox", ExistingWorkPolicy.KEEP, request)
    }
}
