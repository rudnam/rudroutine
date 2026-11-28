package com.rudnam.routine

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.rudnam.routine.core.common.ApplicationScope
import com.rudnam.routine.core.data.repository.RoutineRepository
import com.rudnam.routine.core.datastore.SessionStore
import com.rudnam.routine.nudge.Nudges
import com.rudnam.routine.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The app: while it runs, today's changes (a tick in the app, a fetch)
 * reach the widget and the reminders at once; signing out clears both.
 */
@HiltAndroidApp
class RudRoutineApplication : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    /** WorkManager with Hilt's workers (the outbox), as in RudWallet. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    @Inject lateinit var repository: RoutineRepository

    @Inject lateinit var session: SessionStore

    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            repository.today.collect { today ->
                WidgetUpdater.update(this@RudRoutineApplication, today, signedIn = session.currentToken() != null)
                Nudges.schedule(this@RudRoutineApplication, today)
            }
        }
        scope.launch {
            session.token.map { it != null }.distinctUntilChanged().drop(1).filter { !it }.collect {
                // Signed out (here, or by the server): nothing of this person stays on the phone.
                repository.forget()
                Nudges.cancelAll(this@RudRoutineApplication)
                WidgetUpdater.update(this@RudRoutineApplication, null, signedIn = false)
            }
        }
    }
}
