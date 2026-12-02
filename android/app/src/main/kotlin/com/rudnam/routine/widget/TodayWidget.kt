package com.rudnam.routine.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.widget.RemoteViewsCompat
import com.rudnam.routine.MainActivity
import com.rudnam.routine.R
import com.rudnam.routine.app
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.model.Today
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * The home screen widgets: the routine whose time it is, ticked from the
 * home screen with no app opened, in the web app's "Sky" look (the routine's
 * panel is the colour of the sky at its start time). They draw what the
 * phone has kept at once, then ask the server; a tick shows before the
 * server has it.
 *
 * There are five, one per [WidgetLook]; each is its own entry in the
 * launcher's widget list. [TodayWidget] keeps its name, so widgets placed
 * before there were five stay where they are (as the Sky card).
 */
open class RoutineWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.app()
        // Asked to draw (placed, the phone restarted, the app updated): drawn even if nothing changed.
        WidgetUpdater.update(context, app.routines().today.value, app.session().currentToken() != null, force = true)
        whileReceiving {
            if (app.session().currentToken() != null) app.routines().refresh()
            // The app's collector redraws; if the app isn't running, this does.
            WidgetUpdater.update(context, app.routines().today.value, app.session().currentToken() != null)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TodayWidget.ACTION_TICK) return super.onReceive(context, intent)
        val itemId = intent.getLongExtra(TodayWidget.EXTRA_ITEM, 0)
        val day = intent.getStringExtra(TodayWidget.EXTRA_DAY)?.let(LocalDate::parse) ?: return
        // A checkbox row (Android 12 and later) says what it was toggled to; a tapped row, what it asks for.
        val done = if (intent.hasExtra(RemoteViews.EXTRA_CHECKED)) {
            intent.getBooleanExtra(RemoteViews.EXTRA_CHECKED, true)
        } else {
            intent.getBooleanExtra(TodayWidget.EXTRA_DONE, true)
        }
        val app = context.app()
        whileReceiving {
            // From a next-item widget: its tick fills in first, then the next item rolls up, as on the web.
            if (intent.getBooleanExtra(TodayWidget.EXTRA_FROM_NEXT, false)) {
                WidgetUpdater.showTicked(context, app.routines().today.value, app.session().currentToken() != null)
                delay(TodayWidget.TICKED_MILLIS)
            }
            val repo = app.routines()
            // A tick on a day the phone hasn't fetched yet (just past the day's start): fetch it first.
            if (repo.today.value?.day != day) repo.refresh()
            repo.setDone(day, itemId, done)
            WidgetUpdater.update(context, repo.today.value, app.session().currentToken() != null)
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { WidgetUpdater.forget(context, it) }
    }

    /** Runs [block] after onReceive returns, keeping the broadcast alive until it's done. */
    private fun whileReceiving(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }
}

/** 1 · Sky card: the app's sky panel, the items on a white sheet in it. Ticks from every widget come here. */
class TodayWidget : RoutineWidget() {
    companion object {
        const val ACTION_TICK = "com.rudnam.routine.widget.TICK"
        const val EXTRA_ITEM = "item"
        const val EXTRA_DAY = "day"
        const val EXTRA_DONE = "done"
        const val EXTRA_FROM_NEXT = "from_next"
        /** How long a next-item widget shows its tick filled before the next item comes. */
        const val TICKED_MILLIS = 200L
        const val ROWS = 8
    }
}

/** 2 · Sky band: a plain card with the sky across its top. */
class BandWidget : RoutineWidget()

/** 3 · Next item, small: the count, and the next item to tick. */
class NextWidget : RoutineWidget()

/** 4 · Next item, wide: one row, the next item and a big round tick. */
class StripWidget : RoutineWidget()

/** 5 · See-through: a light veil over the wallpaper, items in two columns. */
class GlassWidget : RoutineWidget()

/** How a widget looks: its layout, and the launcher entry (provider) that shows it. */
enum class WidgetLook(val layout: Int, val provider: Class<out AppWidgetProvider>, val list: Boolean) {
    CARD(R.layout.widget_today, TodayWidget::class.java, list = true),
    BAND(R.layout.widget_band, BandWidget::class.java, list = true),
    NEXT(R.layout.widget_next, NextWidget::class.java, list = false),
    STRIP(R.layout.widget_strip, StripWidget::class.java, list = false),
    GLASS(R.layout.widget_glass, GlassWidget::class.java, list = true),
}

/** The sky at a routine's start time, as in the web app (see .sky in web/src/styles.css). */
enum class Sky(val card: Int, val band: Int, val dot: Int, val label: Int) {
    DAWN(R.drawable.widget_sky_dawn, R.drawable.widget_band_dawn, R.drawable.widget_dot_dawn, R.color.widget_sky_label_dawn),
    DAY(R.drawable.widget_sky_day, R.drawable.widget_band_day, R.drawable.widget_dot_day, R.color.widget_sky_label_day),
    DUSK(R.drawable.widget_sky_dusk, R.drawable.widget_band_dusk, R.drawable.widget_dot_dusk, R.color.widget_sky_label_dusk),
    NIGHT(R.drawable.widget_sky_night, R.drawable.widget_band_night, R.drawable.widget_dot_night, R.color.widget_sky_label_night),
    ;

    companion object {
        fun at(time: LocalTime): Sky = when (time.hour) {
            in 4..9 -> DAWN
            in 10..15 -> DAY
            in 16..19 -> DUSK
            else -> NIGHT
        }
    }
}

/** Draws every widget from what the phone has. */
object WidgetUpdater {
    /** The request code of the lists' tick template (the next-item tick uses item × 2 (+1), which is never negative). */
    private const val TEMPLATE = -1
    private val segments = listOf(R.id.seg_0, R.id.seg_1, R.id.seg_2, R.id.seg_3, R.id.seg_4, R.id.seg_5, R.id.seg_6, R.id.seg_7)
    private val hhmm = DateTimeFormatter.ofPattern("H:mm")

    /**
     * What each widget was last drawn from. A tick reaches the widgets twice, from the tick
     * itself and from the app seeing today change, a few milliseconds apart; only the first
     * of two draws of the same thing tells a flipper to move (see [Drawn]), and the launcher
     * drops an update it's still applying when the next arrives, so the second would often
     * stop the roll. A draw of what a widget already shows isn't sent.
     */
    private val lastDrawn = HashMap<Int, String>()

    /**
     * The next-item widgets' tick, filled: shown as a tap there is taken, before the next item comes.
     * A whole update, not a partial one: a partial one is added to the widget's last update and the
     * launcher applies the lot again, which would roll the item's name in on itself.
     */
    @Synchronized
    fun showTicked(context: Context, today: Today?, signedIn: Boolean) {
        val manager = AppWidgetManager.getInstance(context)
        val now = LocalDateTime.now()
        for (look in listOf(WidgetLook.NEXT, WidgetLook.STRIP)) {
            for (id in manager.getAppWidgetIds(ComponentName(context, look.provider))) {
                draw(context, manager, id, today, signedIn, now, look, ticking = true, force = false)
            }
        }
    }

    /** Forgets what a removed widget showed. */
    @Synchronized
    fun forget(context: Context, widgetId: Int) {
        lastDrawn.remove(widgetId)
        Drawn(context, widgetId).forget()
    }

    /** Draws every widget; [force] draws even those already showing this. One draw at a time, in order. */
    @Synchronized
    fun update(context: Context, today: Today?, signedIn: Boolean, force: Boolean = false) {
        val manager = AppWidgetManager.getInstance(context)
        val now = LocalDateTime.now()
        for (look in WidgetLook.entries) {
            // One at a time: a list's items are tied to its widget's id.
            for (id in manager.getAppWidgetIds(ComponentName(context, look.provider))) {
                draw(context, manager, id, today, signedIn, now, look, ticking = false, force = force)
            }
        }
    }

    private fun draw(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        today: Today?,
        signedIn: Boolean,
        now: LocalDateTime,
        look: WidgetLook,
        ticking: Boolean,
        force: Boolean,
    ) {
        // Everything [views] draws from: the day, the routine whose time it is (its items and ticks), who's in.
        val shown = today?.asOf(now)
        val what = listOf(look, signedIn, ticking, shown?.day, shown?.currentAt(now)).toString()
        if (!force && lastDrawn[id] == what) return
        lastDrawn[id] = what
        manager.updateAppWidget(id, views(context, today, signedIn, now, look, id, Drawn(context, id), ticking))
    }

    internal fun views(
        context: Context,
        kept: Today?,
        signedIn: Boolean,
        now: LocalDateTime,
        look: WidgetLook = WidgetLook.CARD,
        widgetId: Int = 0,
        drawn: Drawn? = null,
        ticking: Boolean = false,
    ): RemoteViews {
        val v = RemoteViews(context.packageName, look.layout)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.header, open)
        if (look.list) {
            v.setViewVisibility(R.id.footer, View.GONE)
            items(context, v, look, widgetId, day = null, routine = null) // empty until there's a routine
        }

        // A new day since the last fetch: the same routines, nothing ticked yet.
        val today = kept?.asOf(now)
        val routine = today?.currentAt(now)
        sky(context, v, look, routine, drawn)
        if (!signedIn || today == null || routine == null) {
            val message = context.getString(if (signedIn) R.string.widget_empty else R.string.widget_signed_out)
            title(v, look, context.getString(R.string.app_name), routine = null)
            meter(context, v, look, null)
            if (look.list) footer(v, message) else next(v, look, drawn, message, at = 0, tick = null, done = false)
            v.setOnClickPendingIntent(R.id.widget_root, open)
            return v
        }
        title(v, look, routine.name, routine)
        meter(context, v, look, routine)
        // "From 6:00", on the card only.
        if (look == WidgetLook.CARD) v.setTextViewText(R.id.`when`, context.getString(R.string.widget_from, routine.startsAt.format(hhmm)))
        if (routine.off) {
            val off = context.getString(R.string.widget_not_today)
            if (look.list) footer(v, off) else next(v, look, drawn, off, at = 0, tick = null, done = false)
            return v
        }
        if (!look.list) {
            val at = routine.items.indexOfFirst { !it.done }
            val item = routine.items.getOrNull(at)
            when {
                routine.finished -> next(v, look, drawn, context.getString(R.string.widget_done, routine.name), at = routine.items.size, tick = null, done = true)
                item == null -> next(v, look, drawn, context.getString(R.string.widget_empty), at = 0, tick = null, done = false)
                else -> next(v, look, drawn, item.name, at, tick = tickIntent(context, today.day, item.id, done = true), done = ticking)
            }
            if (routine.finished || item == null) v.setOnClickPendingIntent(R.id.next_row, open)
            return v
        }
        items(context, v, look, widgetId, today.day, routine)
        // Done needs no line under the list: every item ticked, the count full and the sun bright say it.
        return v
    }

    /**
     * The routine's items as the widget's scrolling list, every one of them, each row a tap to
     * tick or untick it: one broadcast template for the list, each row filling in its item.
     */
    private fun items(context: Context, v: RemoteViews, look: WidgetLook, widgetId: Int, day: LocalDate?, routine: DayRoutine?) {
        val template = PendingIntent.getBroadcast(
            context, TEMPLATE,
            Intent(context, TodayWidget::class.java).setAction(TodayWidget.ACTION_TICK),
            // Mutable, so each row can fill in which item: the intent goes only to this app's own receiver.
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setPendingIntentTemplate(R.id.items, template)
        RemoteViewsCompat.setRemoteAdapter(context, v, widgetId, R.id.items, listItems(context, look, day, routine))
    }

    /** The rows of a list widget: one per item, each filling in which item a tap ticks. */
    internal fun listItems(context: Context, look: WidgetLook, day: LocalDate?, routine: DayRoutine?): RemoteViewsCompat.RemoteCollectionItems {
        val glass = look == WidgetLook.GLASS
        val list = RemoteViewsCompat.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
        if (day != null && routine != null && !routine.off) {
            for (item in routine.items) {
                val row = RemoteViews(context.packageName, if (glass) R.layout.widget_item_glass else R.layout.widget_item)
                val color = when {
                    glass -> if (item.done) 0xB3FFFFFF.toInt() else 0xFFFFFFFF.toInt()
                    else -> context.getColor(if (item.done) R.color.widget_muted else R.color.widget_text)
                }
                val fillIn = Intent()
                    .putExtra(TodayWidget.EXTRA_ITEM, item.id)
                    .putExtra(TodayWidget.EXTRA_DAY, day.toString())
                    .putExtra(TodayWidget.EXTRA_DONE, !item.done)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // layout-v31: the row is a checkbox, its tick animated (drawable/widget_tick_check*).
                    row.setTextViewText(R.id.item, item.name)
                    row.setTextColor(R.id.item, color)
                    row.setCompoundButtonChecked(R.id.item, item.done)
                    row.setOnCheckedChangeResponse(R.id.item, RemoteViews.RemoteResponse.fromFillInIntent(fillIn))
                } else {
                    row.setTextViewText(R.id.item_name, item.name)
                    row.setTextColor(R.id.item_name, color)
                    row.setImageViewResource(
                        R.id.item_tick,
                        when {
                            glass -> if (item.done) R.drawable.widget_tick_on_glass else R.drawable.widget_tick_off_glass
                            else -> if (item.done) R.drawable.widget_tick_on else R.drawable.widget_tick_off
                        },
                    )
                    row.setContentDescription(R.id.item, item.name + if (item.done) " ✓" else "")
                    row.setOnClickFillInIntent(R.id.item, fillIn)
                }
                list.addItem(item.id, row)
            }
        }
        return list.build()
    }

    /** Ticks ([done] true) or unticks one item, from any widget: the broadcast goes to [TodayWidget]. */
    private fun tickIntent(context: Context, day: LocalDate, itemId: Long, done: Boolean): PendingIntent {
        val tick = Intent(context, TodayWidget::class.java)
            .setAction(TodayWidget.ACTION_TICK)
            .putExtra(TodayWidget.EXTRA_ITEM, itemId)
            .putExtra(TodayWidget.EXTRA_DAY, day.toString())
            .putExtra(TodayWidget.EXTRA_DONE, done)
            .putExtra(TodayWidget.EXTRA_FROM_NEXT, true)
        // One request code per item and state, so each row's intent is its own.
        val code = (itemId * 2 + if (done) 0 else 1).toInt()
        return PendingIntent.getBroadcast(context, code, tick, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The sky behind the widget (or its dot), the sun or moon, and the colour of the text on it. */
    private fun sky(context: Context, v: RemoteViews, look: WidgetLook, routine: DayRoutine?, drawn: Drawn?) {
        val sky = routine?.let { Sky.at(it.startsAt) } ?: Sky.DAY
        when (look) {
            WidgetLook.GLASS -> v.setImageViewResource(R.id.dot, sky.dot)
            WidgetLook.BAND -> v.setInt(R.id.band, "setBackgroundResource", sky.band)
            else -> v.setInt(R.id.widget_root, "setBackgroundResource", sky.card)
        }
        if (look != WidgetLook.GLASS) {
            val up = if (sky == Sky.NIGHT) R.drawable.widget_moon else R.drawable.widget_sun_glow
            val down = if (sky == Sky.NIGHT) R.drawable.widget_moon else R.drawable.widget_sun
            val finished = routine?.finished == true
            // Done: the sun (or moon) rises and grows, as on the web app and the app's Today. There
            // are two, each a flipper with an empty view: the sun where its sky puts it, and the
            // bright one, risen and bigger. When the routine is done, the low one rises to the high
            // one's place, fading, as the high one comes from the low one's place (and back down
            // when it's no longer done), so it looks like one sun moving.
            if (drawn.changed("sun", if (finished) 1 else 0)) {
                v.setImageViewResource(R.id.sun, down)
                v.setImageViewResource(R.id.sun_low_off, 0)
                v.setImageViewResource(R.id.sun_high_off, 0)
                v.setImageViewResource(R.id.sun_up, up)
                v.setDisplayedChild(R.id.sun_low_flip, if (finished) 1 else 0)
                v.setDisplayedChild(R.id.sun_high_flip, if (finished) 1 else 0)
            } else {
                // Only a change animates: unchanged, both views of each show what's shown, and which
                // is in front doesn't matter. What was last noted can differ from what's on the screen
                // (the launcher made the views anew, or the app was killed before the note was kept).
                val low = if (finished) 0 else down
                val high = if (finished) up else 0
                v.setImageViewResource(R.id.sun, low)
                v.setImageViewResource(R.id.sun_low_off, low)
                v.setImageViewResource(R.id.sun_high_off, high)
                v.setImageViewResource(R.id.sun_up, high)
            }
        }
        if (look == WidgetLook.GLASS) return
        val ink = ink(context, sky)
        if (look != WidgetLook.STRIP) v.setTextColor(R.id.title, ink)
        when (look) {
            WidgetLook.CARD -> {
                v.setTextColor(R.id.count, ink)
                v.setTextColor(R.id.`when`, context.getColor(sky.label))
            }
            WidgetLook.BAND -> v.setTextColor(R.id.count, ink)
            WidgetLook.NEXT -> {
                v.setTextColor(R.id.count_done, ink)
                v.setTextColor(R.id.count_total, context.getColor(sky.label))
            }
            WidgetLook.STRIP -> {
                v.setTextColor(R.id.label, context.getColor(sky.label))
                v.setTextColor(R.id.next_name, ink)
                v.setTextColor(R.id.next_name_alt, ink)
            }
            WidgetLook.GLASS -> Unit
        }
    }

    private fun ink(context: Context, sky: Sky) = context.getColor(if (sky == Sky.NIGHT) R.color.widget_sky_ink_night else R.color.widget_sky_ink)

    /** The routine's name and count, where this look has them. */
    private fun title(v: RemoteViews, look: WidgetLook, name: String, routine: DayRoutine?) {
        val counted = routine != null && !routine.off
        val count = if (counted) "${routine!!.doneCount} / ${routine.items.size}" else ""
        when (look) {
            WidgetLook.STRIP -> v.setTextViewText(R.id.label, if (counted) "$name · $count" else name)
            WidgetLook.NEXT -> {
                v.setTextViewText(R.id.title, name)
                v.setTextViewText(R.id.count_done, if (counted) routine!!.doneCount.toString() else "")
                v.setTextViewText(R.id.count_total, if (counted) " / ${routine!!.items.size}" else "")
            }
            else -> {
                v.setTextViewText(R.id.title, name)
                v.setTextViewText(R.id.count, count)
            }
        }
    }

    /** One segment per item (up to eight; more items share them), filled as they're ticked. */
    private fun meter(context: Context, v: RemoteViews, look: WidgetLook, routine: DayRoutine?) {
        if (look == WidgetLook.GLASS) return
        val shown = if (routine == null || routine.off) 0 else minOf(routine.items.size, TodayWidget.ROWS)
        v.setViewVisibility(R.id.progress, if (shown == 0) View.GONE else View.VISIBLE)
        if (routine == null || shown == 0) return
        val filled = Math.round(routine.doneCount * shown / routine.items.size.toFloat())
        // Terracotta for what's done (its light shade on a dark sky); the sky's ink, faint, for what's left.
        val sky = Sky.at(routine.startsAt)
        val done = context.getColor(if (sky == Sky.NIGHT) R.color.widget_meter_night else R.color.widget_meter)
        val track = ink(context, sky) and 0x00FFFFFF or 0x30000000
        segments.forEachIndexed { i, seg ->
            v.setViewVisibility(seg, if (i < shown) View.VISIBLE else View.GONE)
            if (i < shown) v.setInt(seg, "setColorFilter", if (i < filled) done else track)
        }
    }

    /**
     * The next item, for the two next-item looks: its name, and the tick that ticks it.
     * The name is in one of two views: when the next item moves on ([at], its index, changes),
     * the other one shows it, so it rolls up as the old one goes. The other view, not the one
     * [at] is odd or even for: [at] can move on by two or more (the last item left ticked when
     * those after it already were), and the name would then roll in on itself.
     *
     * Only a change animates. A flipper plays its animation whenever it's told which view
     * to show, even the one it shows, and the launcher applies every update in full. So
     * when nothing moved on, both views get the name and the flipper isn't told anything.
     */
    private fun next(v: RemoteViews, look: WidgetLook, drawn: Drawn?, name: String, at: Int, tick: PendingIntent?, done: Boolean) {
        val side = drawn.moved("next", at)
        if (side != null) {
            v.setTextViewText(if (side == 0) R.id.next_name else R.id.next_name_alt, name)
            v.setDisplayedChild(R.id.next_flip, side)
        } else {
            v.setTextViewText(R.id.next_name, name)
            v.setTextViewText(R.id.next_name_alt, name)
        }
        val ticked = if (done) 1 else 0
        if (drawn.changed("tick", ticked)) {
            v.setImageViewResource(R.id.tick_off, R.drawable.widget_tick_off)
            v.setImageViewResource(R.id.tick_on, R.drawable.widget_tick_on)
            v.setDisplayedChild(R.id.tick_flip, ticked)
        } else {
            // Both views show the tick as it is, so a filled one left in front (what was noted
            // differing from the screen) can't keep a tick on an item that isn't done.
            val shown = if (done) R.drawable.widget_tick_on else R.drawable.widget_tick_off
            v.setImageViewResource(R.id.tick_off, shown)
            v.setImageViewResource(R.id.tick_on, shown)
        }
        v.setViewVisibility(R.id.tick_flip, if (tick == null && !done) View.GONE else View.VISIBLE)
        if (tick != null) {
            v.setOnClickPendingIntent(R.id.next_row, tick)
            v.setContentDescription(R.id.next_row, name)
        }
    }

    private fun footer(v: RemoteViews, text: String) {
        v.setViewVisibility(R.id.footer, View.VISIBLE)
        v.setTextViewText(R.id.footer, text)
    }
}

/**
 * What a widget last showed in each of its flippers, kept so that a redraw that changes nothing
 * doesn't play a flipper's animation again. Kept on disk: the app's process comes and goes.
 */
internal class Drawn(context: Context, private val widgetId: Int) {
    private val prefs = context.getSharedPreferences("widget_drawn", Context.MODE_PRIVATE)

    /**
     * Whether [flipper] now shows something else than [shown], noting [shown]. Not the first
     * time (a widget just placed, or its note lost): its two views then both show what's shown,
     * and nothing animates. The flippers animate the first view they're told to show
     * (animateFirstView): the launcher makes a widget's views anew now and then (it restarted,
     * the widget was resized), and the bright sun, told once per routine, would often be the
     * first a flipper is told after that, coming in with no animation.
     */
    fun changed(flipper: String, shown: Int): Boolean {
        val key = "$widgetId.$flipper"
        val known = prefs.contains(key)
        if (known && prefs.getInt(key, 0) == shown) return false
        prefs.edit().putInt(key, shown).apply()
        return known
    }

    /**
     * When the two-view [flipper] now shows something else than [shown] (or it isn't known): the
     * view to show it in, the other one than last time, noting both. Null when nothing changed.
     */
    fun moved(flipper: String, shown: Int): Int? {
        val key = "$widgetId.$flipper.side"
        if (!changed(flipper, shown)) {
            // The first time, the view a widget starts with (a flipper shows its first view).
            if (!prefs.contains(key)) prefs.edit().putInt(key, 0).apply()
            return null
        }
        val side = 1 - prefs.getInt(key, 0)
        prefs.edit().putInt(key, side).apply()
        return side
    }

    fun forget() {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith("$widgetId.") }.forEach(edit::remove)
        edit.apply()
    }
}

/** Without a [Drawn] (a preview, a test), every flipper is told what to show. */
private fun Drawn?.changed(flipper: String, shown: Int) = this?.changed(flipper, shown) ?: true

/** Without a [Drawn], the view by whether [shown] is odd or even. */
private fun Drawn?.moved(flipper: String, shown: Int) = if (this == null) shown % 2 else moved(flipper, shown)
