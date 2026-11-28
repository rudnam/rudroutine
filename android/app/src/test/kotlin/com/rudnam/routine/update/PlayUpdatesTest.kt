package com.rudnam.routine.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Play's answer, as the notice above the tabs shows it (FakeAppUpdateManager plays Play). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PlayUpdatesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fake = FakeAppUpdateManager(context)
    private var now = 0L
    private val updates = PlayUpdates(fake, context.getSharedPreferences("updates-test", Context.MODE_PRIVATE).apply { edit().clear().commit() }) { now }

    @Test
    fun `nothing newer, nothing shown`() = runTest {
        updates.check()
        assertEquals(UpdateState.None, updates.state.value)
    }

    @Test
    fun `a newer build is offered, and Later hides it until a newer one`() = runTest {
        fake.setUpdateAvailable(5)
        updates.check()
        assertEquals(UpdateState.Available(5), updates.state.value)

        updates.later()
        assertEquals(UpdateState.None, updates.state.value)
        updates.check(force = true)
        assertEquals(UpdateState.None, updates.state.value)

        fake.setUpdateAvailable(6)
        updates.check(force = true)
        assertEquals(UpdateState.Available(6), updates.state.value)
    }

    @Test
    fun `Play is asked at most hourly`() = runTest {
        updates.check()
        fake.setUpdateAvailable(5)
        now += 30 * 60 * 1000L
        updates.check()
        assertEquals(UpdateState.None, updates.state.value)
        now += 31 * 60 * 1000L
        updates.check()
        assertEquals(UpdateState.Available(5), updates.state.value)
    }
}
