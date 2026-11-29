package com.rudnam.routine.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.data.repository.SyncResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Syncs the phone's routines with the server once there's a connection,
 * and tries again later if it's lost meanwhile. WorkManager runs it even if
 * the app has closed since. (Still called OutboxWorker, the name earlier
 * versions queued it under, so work queued before an update still runs.)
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

/** Asks for a sync: soon, after a change; and now and then, for changes made elsewhere. */
interface OutboxScheduler {
    /** A change was made here: sync once there's a connection. */
    fun schedule()

    /** Sync every few hours while signed in, so the widget and reminders see the website's changes. */
    fun keepInStep() {}

    /** Signed out: nothing more to sync. */
    fun cancel() {}
}

@Singleton
internal class WorkManagerOutboxScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : OutboxScheduler {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(online)
            // A moment's wait, so a few ticks in a row go in one sync.
            .setInitialDelay(2, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request)
    }

    override fun keepInStep() {
        val request = PeriodicWorkRequestBuilder<OutboxWorker>(6, TimeUnit.HOURS).setConstraints(online).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        WorkManager.getInstance(context).run {
            cancelUniqueWork(ONCE)
            cancelUniqueWork(PERIODIC)
        }
    }

    private companion object {
        const val ONCE = "outbox"
        const val PERIODIC = "sync"
    }
}
