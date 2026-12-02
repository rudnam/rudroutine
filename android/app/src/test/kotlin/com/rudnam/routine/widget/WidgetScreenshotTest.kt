package com.rudnam.routine.widget

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.ViewFlipper
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.rudnam.routine.R
import com.rudnam.routine.core.testing.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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

    private fun draw(
        name: String,
        now: LocalDateTime,
        signedIn: Boolean = true,
        today: com.rudnam.routine.core.model.Today? = Sample.today,
        look: WidgetLook = WidgetLook.CARD,
    ): View {
        val parent = FrameLayout(context)
        val view = WidgetUpdater.views(context, today, signedIn, now, look).apply(context, parent)
        val density = context.resources.displayMetrics.density
        // About its default size on a home screen five icons wide.
        val (wdp, hdp) = when (look) {
            WidgetLook.CARD, WidgetLook.BAND -> 300 to 300
            WidgetLook.NEXT -> 150 to 150
            WidgetLook.STRIP -> 380 to 76
            WidgetLook.GLASS -> 380 to 190
        }
        val w = (wdp * density).toInt()
        val h = (hdp * density).toInt()
        // A wallpaper's blue behind the widget, so its corners (and the see-through one) show.
        parent.setBackgroundColor(0xFF5C6E95.toInt())
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, w, h)
        // As it looks once its flippers' animations are over.
        settle(view)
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

    @Test
    fun `the sky band lists the items`() {
        val v = draw("band", Sample.day.atTime(LocalTime.of(6, 30)), look = WidgetLook.BAND)
        assertEquals("Morning", v.findViewById<TextView>(R.id.title).text)
        assertEquals("2 / 5", v.findViewById<TextView>(R.id.count).text)
        // The launcher fills the list on a phone; here its rows are checked as they're built.
        assertEquals(5, WidgetUpdater.listItems(context, WidgetLook.BAND, Sample.day, Sample.today.routines.first()).itemCount)
    }

    private fun settle(v: View) {
        v.clearAnimation()
        if (v is android.view.ViewGroup) (0 until v.childCount).forEach { settle(v.getChildAt(it)) }
    }

    // Whether a flipper animates the view it's told to show next, as ViewAnimator.showOnly decides it:
    // not the first one it's told (since its views were made) unless animateFirstView is set.
    // Robolectric plays (and clears) animations its own way, so this is read from the flipper.
    private fun field(flip: ViewFlipper, name: String) =
        android.widget.ViewAnimator::class.java.getDeclaredField(name).apply { isAccessible = true }.getBoolean(flip)

    /** Whether [flip] has been told which view to show since its views were made. */
    private fun told(flip: ViewFlipper) = !field(flip, "mFirstTime")

    private fun animatesNext(flip: ViewFlipper) = told(flip) || field(flip, "mAnimateFirstTime")

    /** The drawable a sun's flipper shows in front (null: none, the empty view). */
    private fun shownSun(flip: ViewFlipper) =
        (flip.getChildAt(flip.displayedChild) as ImageView).drawable?.let { shadowOf(it).createdFromResId }

    /** The next item's name as shown: the one of its two views in front. */
    private fun shownNext(v: View): CharSequence {
        val flip = v.findViewById<ViewFlipper>(R.id.next_flip)
        return (flip.getChildAt(flip.displayedChild) as TextView).text
    }

    @Test
    fun `a long routine's items all go in the list, which scrolls`() {
        val long = Sample.today.copy(
            routines = Sample.today.routines.map { r ->
                if (r.id != 1L) r else r.copy(items = (1L..14L).map { com.rudnam.routine.core.model.DayItem(100 + it, "Step $it", done = it <= 3) })
            },
        )
        val v = draw("long", Sample.day.atTime(LocalTime.of(6, 30)), today = long)
        assertEquals("3 / 14", v.findViewById<TextView>(R.id.count).text)
        assertEquals(14, WidgetUpdater.listItems(context, WidgetLook.CARD, Sample.day, long.routines.first()).itemCount)
    }

    @Test
    fun `the small widget offers the next item`() {
        val v = draw("next", Sample.day.atTime(LocalTime.of(6, 30)), look = WidgetLook.NEXT)
        assertEquals("2", v.findViewById<TextView>(R.id.count_done).text)
        assertEquals("Stretch", shownNext(v))
    }

    @Test
    fun `the wide strip offers the next item`() {
        val v = draw("strip", Sample.day.atTime(LocalTime.of(6, 30)), look = WidgetLook.STRIP)
        assertEquals("Morning · 2 / 5", v.findViewById<TextView>(R.id.label).text)
        assertEquals("Stretch", shownNext(v))
    }

    @Test
    fun `the next-item widgets' tap ticks the next item`() {
        for (look in listOf(WidgetLook.NEXT, WidgetLook.STRIP)) {
            WidgetUpdater.views(context, Sample.today, signedIn = true, Sample.day.atTime(LocalTime.of(6, 30)), look)
            // The tap is the tick for Stretch (item 13), the first not done: done = true.
            val tick = PendingIntent.getBroadcast(
                context, 13 * 2,
                Intent(context, TodayWidget::class.java).setAction(TodayWidget.ACTION_TICK),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            assertNotNull("$look has no tick for Stretch", tick)
            val sent = shadowOf(tick).savedIntent
            assertEquals(13L, sent.getLongExtra(TodayWidget.EXTRA_ITEM, 0))
            assertEquals(true, sent.getBooleanExtra(TodayWidget.EXTRA_DONE, false))
        }
    }

    @Test
    fun `the next item moves on in the other of its two views, so it rolls up`() {
        val at = Sample.day.atTime(LocalTime.of(6, 30))
        val ticked = Sample.today.copy(
            routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { if (it.name == "Stretch") it.copy(done = true) else it }) },
        )
        for (look in listOf(WidgetLook.NEXT, WidgetLook.STRIP)) {
            val parent = FrameLayout(context)
            val v = WidgetUpdater.views(context, Sample.today, signedIn = true, at, look).apply(context, parent)
            val before = v.findViewById<ViewFlipper>(R.id.next_flip).displayedChild
            assertEquals("Stretch", shownNext(v))
            // As the launcher does with an update of the same layout: applied to the views it has.
            WidgetUpdater.views(context, ticked, signedIn = true, at, look).reapply(context, v)
            assertEquals("Tidy up a bit", shownNext(v))
            assertEquals(1 - before, v.findViewById<ViewFlipper>(R.id.next_flip).displayedChild)
            // The tick is empty again, ready for the next item.
            assertEquals(0, v.findViewById<ViewFlipper>(R.id.tick_flip).displayedChild)
        }
    }

    @Test
    fun `a filled tick left in front shows empty when the item isn't done`() {
        // What was noted (empty) differs from the screen (filled in front): e.g. the app was killed
        // between the tap's filled tick and the redraw after it, before the note was kept.
        val at = Sample.day.atTime(LocalTime.of(6, 30))
        for ((id, look) in listOf(WidgetLook.NEXT, WidgetLook.STRIP).withIndex()) {
            val drawn = Drawn(context, 100 + id)
            val v = WidgetUpdater.views(context, Sample.today, signedIn = true, at, look, 100 + id, drawn).apply(context, FrameLayout(context))
            val flip = v.findViewById<ViewFlipper>(R.id.tick_flip)
            flip.displayedChild = 1
            WidgetUpdater.views(context, Sample.today, signedIn = true, at, look, 100 + id, drawn).reapply(context, v)
            val front = flip.getChildAt(flip.displayedChild) as ImageView
            assertEquals("$look kept a tick", R.drawable.widget_tick_off, shadowOf(front.drawable).createdFromResId)
        }
    }

    @Test
    fun `a tap rolls the next item in once, not the ticked one in on itself`() {
        // A flipper replays its roll whenever it's told which view to show, even the one in front,
        // and the launcher applies every update in full. So a redraw that changes nothing mustn't
        // tell it: here, a view put in front by hand stays in front if it isn't told.
        val at = Sample.day.atTime(LocalTime.of(6, 30))
        val ticked = Sample.today.copy(
            routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { if (it.name == "Stretch") it.copy(done = true) else it }) },
        )
        for ((id, look) in listOf(WidgetLook.NEXT, WidgetLook.STRIP).withIndex()) {
            val drawn = Drawn(context, id)
            val v = WidgetUpdater.views(context, Sample.today, signedIn = true, at, look, id, drawn).apply(context, FrameLayout(context))
            val flip = v.findViewById<ViewFlipper>(R.id.next_flip)
            val front = flip.displayedChild
            // The tap: the tick fills, and Stretch isn't rolled in again.
            flip.displayedChild = 1 - front
            WidgetUpdater.views(context, Sample.today, signedIn = true, at, look, id, drawn, ticking = true).reapply(context, v)
            assertEquals("$look rolled Stretch in again", 1 - front, flip.displayedChild)
            assertEquals("Stretch", shownNext(v))
            assertEquals(1, v.findViewById<ViewFlipper>(R.id.tick_flip).displayedChild)
            // Then the next item rolls in, in the other view.
            flip.displayedChild = front
            WidgetUpdater.views(context, ticked, signedIn = true, at, look, id, drawn).reapply(context, v)
            assertEquals(1 - front, flip.displayedChild)
            assertEquals("Tidy up a bit", shownNext(v))
            // Drawn again (the app and the tap both draw): it isn't rolled in a second time.
            flip.displayedChild = front
            WidgetUpdater.views(context, ticked, signedIn = true, at, look, id, drawn).reapply(context, v)
            assertEquals("$look rolled Tidy up a bit in again", front, flip.displayedChild)
            // Both views have the name, so whichever is in front (or a launcher drawing it anew) shows it.
            assertEquals("Tidy up a bit", shownNext(v))
            assertEquals("Tidy up a bit", v.findViewById<TextView>(R.id.next_name).text)
            assertEquals("Tidy up a bit", v.findViewById<TextView>(R.id.next_name_alt).text)
        }
    }

    @Test
    fun `the last item ticked rolls the done line in, even with the items after it ticked before`() {
        // Everything but Weigh in (the second of five) is ticked: the next item goes from the
        // second to past the fifth, two views on, so by odd or even it'd be the same view again.
        val at = Sample.day.atTime(LocalTime.of(6, 30))
        fun ticked(vararg ids: Long) = Sample.today.copy(
            routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { it.copy(done = it.id in ids) }) },
        )
        val left = ticked(11L, 13L, 14L, 15L)
        val done = ticked(11L, 12L, 13L, 14L, 15L)
        for ((id, look) in listOf(WidgetLook.NEXT, WidgetLook.STRIP).withIndex()) {
            val drawn = Drawn(context, 200 + id)
            val v = WidgetUpdater.views(context, left, signedIn = true, at, look, 200 + id, drawn).apply(context, FrameLayout(context))
            val flip = v.findViewById<ViewFlipper>(R.id.next_flip)
            val front = flip.displayedChild
            val name = shownNext(v)
            WidgetUpdater.views(context, left, signedIn = true, at, look, 200 + id, drawn, ticking = true).reapply(context, v)
            WidgetUpdater.views(context, done, signedIn = true, at, look, 200 + id, drawn).reapply(context, v)
            assertEquals("$look rolled the done line in on itself", 1 - front, flip.displayedChild)
            assertEquals("Morning done.", shownNext(v))
            // The one going out still shows the item ticked.
            assertEquals(name, (flip.getChildAt(front) as TextView).text)
        }
    }

    @Test
    fun `the sun rises and grows when the routine is done, even in views the launcher made anew`() {
        val at = Sample.day.atTime(LocalTime.of(6, 30))
        val left = Sample.today.copy(
            routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { it.copy(done = it.id != 15L) }) },
        )
        val done = Sample.today.copy(routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { it.copy(done = true) }) })
        for ((id, look) in listOf(WidgetLook.CARD, WidgetLook.BAND, WidgetLook.NEXT, WidgetLook.STRIP).withIndex()) {
            val drawn = Drawn(context, 300 + id)
            // Drawn before (the sun's note kept), then the launcher makes the views anew from the last update.
            WidgetUpdater.views(context, left, signedIn = true, at, look, 300 + id, drawn)
            val v = WidgetUpdater.views(context, left, signedIn = true, at, look, 300 + id, drawn).apply(context, FrameLayout(context))
            val low = v.findViewById<ViewFlipper>(R.id.sun_low_flip)
            val high = v.findViewById<ViewFlipper>(R.id.sun_high_flip)
            assertEquals("$look's sun", R.drawable.widget_sun, shownSun(low))
            assertEquals("$look's risen sun shows before it's done", null, shownSun(high))
            for (flip in listOf(low, high)) {
                assertEquals("$look's sun was told to show a view on a redraw", false, told(flip))
                // The first view each is told to show since the views were made: it animates only
                // because the flippers animate the first one too.
                assertEquals("$look's sun won't rise", true, animatesNext(flip))
            }
            // The last item ticked: the low sun goes (rising to the high one's place), the risen one comes.
            WidgetUpdater.views(context, done, signedIn = true, at, look, 300 + id, drawn).reapply(context, v)
            assertEquals(1, low.displayedChild)
            assertEquals(1, high.displayedChild)
            assertEquals("$look's sun stays down once it's done", null, shownSun(low))
            assertEquals(R.drawable.widget_sun_glow, shownSun(high))
            // An item unticked: back down.
            WidgetUpdater.views(context, left, signedIn = true, at, look, 300 + id, drawn).reapply(context, v)
            assertEquals(R.drawable.widget_sun, shownSun(low))
            assertEquals(null, shownSun(high))
        }
    }

    @Test
    fun `the risen sun is where the sunrise animations take the sun`() {
        // widget_sun_rise_*.xml and widget_sun_set_*.xml move a sun 30% of its size up and make it
        // 1.2 times as big: each layout's high sun must be there, or the two wouldn't meet.
        val density = context.resources.displayMetrics.density
        for (layout in listOf(R.layout.widget_today, R.layout.widget_band, R.layout.widget_next, R.layout.widget_strip)) {
            val v = android.view.LayoutInflater.from(context).inflate(layout, FrameLayout(context), false)
            fun box(id: Int) = (v.findViewById<View>(id).layoutParams as FrameLayout.LayoutParams).let {
                // From the top and from the end: size, centre down, centre in.
                Triple(it.width / density, it.topMargin / density + it.height / density / 2, it.marginEnd / density + it.width / density / 2)
            }
            val (lowSize, lowDown, lowIn) = box(R.id.sun_low_flip)
            val (highSize, highDown, highIn) = box(R.id.sun_high_flip)
            val name = context.resources.getResourceEntryName(layout)
            assertEquals("$name: the risen sun's size", lowSize * 1.2f, highSize, 1f)
            assertEquals("$name: how far the sun rises", lowSize * 0.3f, lowDown - highDown, 1f)
            assertEquals("$name: the sun rises straight up", lowIn, highIn, 1f)
        }
    }

    @Test
    fun `a widget just placed shows what it shows, with nothing animating`() {
        val at = Sample.day.atTime(LocalTime.of(6, 30))
        val v = WidgetUpdater.views(context, Sample.today, signedIn = true, at, WidgetLook.NEXT, 400, Drawn(context, 400)).apply(context, FrameLayout(context))
        for (flipper in listOf(R.id.sun_low_flip, R.id.sun_high_flip, R.id.next_flip, R.id.tick_flip)) {
            val flip = v.findViewById<ViewFlipper>(flipper)
            assertEquals(false, told(flip))
        }
        assertEquals("Stretch", shownNext(v))
    }

    @Test
    fun `the see-through widget lists the items in two columns`() {
        val v = draw("glass", Sample.day.atTime(LocalTime.of(6, 30)), look = WidgetLook.GLASS)
        assertEquals("Morning", v.findViewById<TextView>(R.id.title).text)
        assertEquals(5, WidgetUpdater.listItems(context, WidgetLook.GLASS, Sample.day, Sample.today.routines.first()).itemCount)
    }

    @Test
    fun `a finished routine adds no line under a list widget's items`() {
        val done = Sample.today.copy(routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { it.copy(done = true) }) })
        val v = draw("card-done", Sample.day.atTime(LocalTime.of(6, 30)), today = done)
        assertEquals("5 / 5", v.findViewById<TextView>(R.id.count).text)
        assertEquals(View.GONE, v.findViewById<TextView>(R.id.footer).visibility)
    }

    @Test
    fun `a finished routine says so on the small widget`() {
        val done = Sample.today.copy(routines = Sample.today.routines.map { r -> r.copy(items = r.items.map { it.copy(done = true) }) })
        val v = draw("next-done", Sample.day.atTime(LocalTime.of(6, 30)), today = done, look = WidgetLook.NEXT)
        assertEquals("Morning done.", shownNext(v))
    }

    @Test
    fun `the widget list shows a preview of each`() {
        val previews = mapOf(
            "card" to R.layout.widget_today_preview, "band" to R.layout.widget_band_preview, "next" to R.layout.widget_next_preview,
            "strip" to R.layout.widget_strip_preview, "glass" to R.layout.widget_glass_preview,
        )
        val density = context.resources.displayMetrics.density
        for ((name, layout) in previews) {
            val parent = FrameLayout(context)
            val view = android.view.LayoutInflater.from(context).inflate(layout, parent, false)
            val (wdp, hdp) = if (name == "next") 150 to 150 else if (name == "strip") 380 to 76 else if (name == "glass") 380 to 190 else 300 to 300
            val w = (wdp * density).toInt()
            val h = (hdp * density).toInt()
            parent.setBackgroundColor(0xFF5C6E95.toInt())
            parent.addView(view, FrameLayout.LayoutParams(w, h))
            parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            parent.layout(0, 0, w, h)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            parent.draw(Canvas(bitmap))
            bitmap.captureRoboImage("build/outputs/roborazzi/widget-preview-$name.png")
            if (name != "strip" && name != "next") assertEquals(View.VISIBLE, view.findViewById<View>(R.id.row_4).visibility)
        }
    }

    @Test
    fun `the sky follows the routine's start time`() {
        assertEquals(Sky.DAWN, Sky.at(LocalTime.of(4, 0)))
        assertEquals(Sky.DAY, Sky.at(LocalTime.of(15, 0)))
        assertEquals(Sky.DUSK, Sky.at(LocalTime.of(19, 59)))
        assertEquals(Sky.NIGHT, Sky.at(LocalTime.of(22, 30)))
    }
}
