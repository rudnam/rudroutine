package com.rudnam.routine.update

import android.content.SharedPreferences
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.requestAppUpdateInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where an update from Play stands, for the notice above the tabs. */
sealed interface UpdateState {
    /** Nothing to offer (or not installed from Play, which is left alone). */
    data object None : UpdateState

    /** Play has a newer build: Update or Later. */
    data class Available(val versionCode: Int) : UpdateState

    /** Downloading in the background, while the app is used. */
    data object Downloading : UpdateState

    /** Downloaded: Restart installs it. */
    data object Ready : UpdateState
}

/**
 * Asks Play whether a newer build is out (Play's in-app updates, the flexible
 * kind: it downloads while the app is used, then a restart installs it). The
 * app checks when it starts and, at most hourly, when it comes back into view,
 * as SamFran's does. "Later" hides a build until a still newer one is out.
 * A copy not installed from Play gets no answer from Play, and nothing shows.
 */
class PlayUpdates(
    private val manager: AppUpdateManager,
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var info: AppUpdateInfo? = null
    /** When Play was last asked; null until it has been, so the first check always runs. */
    private var lastCheck: Long? = null

    private val listener = InstallStateUpdatedListener { s ->
        _state.value = when (s.installStatus()) {
            InstallStatus.DOWNLOADED -> UpdateState.Ready
            InstallStatus.PENDING, InstallStatus.DOWNLOADING -> UpdateState.Downloading
            InstallStatus.INSTALLED -> UpdateState.None
            // Failed or cancelled: offer it again.
            else -> info?.let { offer(it) } ?: UpdateState.None
        }
    }

    /** While the app is in view: hears how a download goes. */
    fun listen() = manager.registerListener(listener)

    fun stopListening() = manager.unregisterListener(listener)

    /** Asks Play, unless it was asked within the hour ([force] asks anyway). */
    suspend fun check(force: Boolean = false) {
        val now = clock()
        val last = lastCheck
        if (!force && last != null && now - last < HOUR) return
        lastCheck = now
        val i = try {
            manager.requestAppUpdateInfo()
        } catch (e: Exception) {
            // Not from Play, offline, or Play isn't on the phone: nothing to offer.
            return
        }
        info = i
        _state.value = when {
            i.installStatus() == InstallStatus.DOWNLOADED -> UpdateState.Ready
            i.installStatus() == InstallStatus.DOWNLOADING || i.installStatus() == InstallStatus.PENDING -> UpdateState.Downloading
            else -> offer(i)
        }
    }

    private fun offer(i: AppUpdateInfo): UpdateState {
        val code = i.availableVersionCode()
        val available = i.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && i.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
        return if (available && code > prefs.getInt(DISMISSED, 0)) UpdateState.Available(code) else UpdateState.None
    }

    /** Update: Play downloads it in the background (after its own confirmation). */
    fun start(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        val i = info ?: return
        manager.startUpdateFlowForResult(i, launcher, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build())
    }

    /** Later: not this build again; a newer one shows. */
    fun later() {
        val s = _state.value as? UpdateState.Available ?: return
        prefs.edit().putInt(DISMISSED, s.versionCode).apply()
        _state.value = UpdateState.None
    }

    /** Restart: installs the downloaded build, which restarts the app. */
    fun restart() = manager.completeUpdate()

    private companion object {
        const val HOUR = 60 * 60 * 1000L
        const val DISMISSED = "dismissed_version_code"
    }
}
