package com.rudnam.routine

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.rudnam.routine.update.PlayUpdates
import kotlinx.coroutines.launch
import com.rudnam.routine.core.data.repository.GoogleReturn
import com.rudnam.routine.core.data.repository.GoogleReturns
import com.rudnam.routine.core.datastore.Appearance
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.ui.RudRoutineApp
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The one activity. An AppCompatActivity, so the language picked in the
 * app (per-app language) applies on older Android too.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var googleReturns: GoogleReturns

    private val viewModel: MainActivityViewModel by viewModels()

    /** A newer build from Play (update/PlayUpdates.kt): asked when the app starts and, at most hourly, comes back. */
    private val updates by lazy {
        PlayUpdates(AppUpdateManagerFactory.create(this), getSharedPreferences("updates", MODE_PRIVATE))
    }

    override fun onStart() {
        super.onStart()
        updates.listen()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { updates.check() }
    }

    override fun onStop() {
        updates.stopListening()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { viewModel.uiState.value == MainUiState.Loading }
        enableEdgeToEdge()
        if (savedInstanceState == null) route(intent)
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val ready = state as? MainUiState.Ready ?: return@setContent
            val dark = when (ready.appearance) {
                Appearance.Light -> false
                Appearance.Dark -> true
                Appearance.System -> isSystemInDarkTheme()
            }
            RoutineTheme(darkTheme = dark) { RudRoutineApp(signedIn = ready.signedIn, updates = updates) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    /** <package>://auth?… : Google sign-in coming back from the browser, for the sign-in page. */
    private fun route(intent: Intent) {
        val data = intent.data ?: return
        if (data.host == "auth") {
            googleReturns.send(GoogleReturn(data.getQueryParameter("code"), data.getQueryParameter("signin_error")))
            intent.data = null // handled: not again if the activity is remade
        }
    }
}
