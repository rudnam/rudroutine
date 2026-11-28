package com.rudnam.routine.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.rudnam.routine.R
import com.rudnam.routine.core.testing.Sample
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.LocalTime

/** The Today widget as the launcher draws it, into build/outputs/roborazzi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class WidgetScreenshotTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun draw(name: String, now: LocalDateTime, signedIn: Boolean = true, today: com.rudnam.routine.core.model.Today? = Sample.today): View {
        val parent = FrameLayout(context)
        val view = WidgetUpdater.views(context, today, signedIn, now).apply(context, parent)
        val density = context.resources.displayMetrics.density
        val w = (260 * density).toInt()
        val h = (330 * density).toInt()
        // A launcher's grey behind the widget, so its corners show.
        parent.setBackgroundColor(0xFFD9D6CE.toInt())
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        bitmap.captureRoboImage("build/outputs/roborazzi/widget-$name.png")
        return view
    }

    @Test
    fun morning() {
        val v = draw("morning", Sample.day.atTime(LocalTime.of(6, 30)))
        assertEquals("Morning", v.findViewById<TextView>(R.id.title).text)
        assertEquals("2 / 5", v.findViewById<TextView>(R.id.count).text)
    }

    @Test
    fun `the evening shows from three`() {
        val v = draw("evening", Sample.day.atTime(LocalTime.of(21, 0)))
        assertEquals("Evening", v.findViewById<TextView>(R.id.title).text)
    }

    @Test
    fun `a new day starts with nothing ticked`() {
        val v = draw("next-day", Sample.day.plusDays(1).atTime(LocalTime.of(6, 0)))
        assertEquals("0 / 5", v.findViewById<TextView>(R.id.count).text)
    }

    @Test
    fun `signed out asks to open the app`() {
        val v = draw("signed-out", Sample.day.atTime(LocalTime.of(6, 0)), signedIn = false, today = null)
        assertEquals(View.VISIBLE, v.findViewById<TextView>(R.id.footer).visibility)
    }
}
