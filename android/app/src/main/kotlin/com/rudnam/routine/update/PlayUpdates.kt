package com.rudnam.routine.update

import android.app.Activity
import android.content.SharedPreferences
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.requestAppUpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where an update from Play stands, for the notice above the tabs. */
sealed interface UpdateState {
    /** Nothing to offer (or not installed from Play, which is left alone). */
    data object None : UpdateState

    /** Play has a newer build (or one whose install was interrupted): Update or Later. */
    data class Available(val versionCode: Int) : UpdateState
}

/**
 * Asks Play whether a newer build is out, and updates the way SamFran and
 * RudWallet do: "Update" opens Play's own full-screen update (the immediate
 * kind), which downloads and installs it and reopens the app, so the app
 * never shows a download of its own. An update started and interrupted
 * (the app closed mid-way) is offered again, to finish it. The app checks
 * when it starts and, at most hourly, when it comes back into view. "Later"
 * hides a build until a still newer one is out. A copy not installed from
 * Play gets no answer from Play, and nothing shows.
 */
class PlayUpdates(
    private val manager: AppUpdateManager,
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** When Play was last asked; null until it has been, so the first check always runs. */
    private var lastCheck: Long? = null

    /** Asks Play, unless it was asked within the hour ([force] asks anyway). */
    suspend fun check(force: Boolean = false) {
        val now = clock()
        val last = lastCheck
        if (!force && last != null && now - last < HOUR) return
        lastCheck = now
        val i = info() ?: return
        _state.value = when {
            i.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> UpdateState.Available(i.availableVersionCode())
            i.installable() && i.availableVersionCode() > prefs.getInt(DISMISSED, 0) -> UpdateState.Available(i.availableVersionCode())
            else -> UpdateState.None
        }
    }

    /**
     * Update: Play's update screen over [activity]. False if Play has nothing
     * to install after all (the caller opens the Play Store page instead).
     */
    suspend fun start(activity: Activity): Boolean {
        val i = info() ?: return false
        val ready = i.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS || i.installable()
        if (!ready) return false
        manager.startUpdateFlow(i, activity, AppUpdateOptions.defaultOptions(AppUpdateType.IMMEDIATE))
        return true
    }

    /** Later: not this build again; a newer one shows. */
    fun later() {
        val s = _state.value as? UpdateState.Available ?: return
        prefs.edit().putInt(DISMISSED, s.versionCode).apply()
        _state.value = UpdateState.None
    }

    private suspend fun info(): AppUpdateInfo? = try {
        manager.requestAppUpdateInfo()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null // not from Play, offline, or Play isn't on the phone: nothing to offer
    }

    private fun AppUpdateInfo.installable() =
        updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)

    private companion object {
        const val HOUR = 60 * 60 * 1000L
        const val DISMISSED = "dismissed_version_code"
    }
}
