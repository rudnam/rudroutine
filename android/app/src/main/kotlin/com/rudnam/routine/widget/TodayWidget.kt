package com.rudnam.routine.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.rudnam.routine.MainActivity
import com.rudnam.routine.R
import com.rudnam.routine.app
import com.rudnam.routine.core.model.Today
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The home screen widget: the routine whose time it is, ticked from the
 * home screen with no app opened. It draws what the phone has kept at once,
 * then asks the server; a tick shows before the server has it.
 */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.app()
        WidgetUpdater.update(context, app.routines().today.value, app.session().currentToken() != null)
        whileReceiving {
            if (app.session().currentToken() != null) app.routines().refresh()
            // The app's collector redraws; if the app isn't running, this does.
            WidgetUpdater.update(context, app.routines().today.value, app.session().currentToken() != null)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TICK) return super.onReceive(context, intent)
        val itemId = intent.getLongExtra(EXTRA_ITEM, 0)
        val day = intent.getStringExtra(EXTRA_DAY)?.let(LocalDate::parse) ?: return
        val done = intent.getBooleanExtra(EXTRA_DONE, true)
        val app = context.app()
        whileReceiving {
            val repo = app.routines()
            // A tick on a day the phone hasn't fetched yet (just past the day's start): fetch it first.
            if (repo.today.value?.day != day) repo.refresh()
            repo.setDone(day, itemId, done)
            WidgetUpdater.update(context, repo.today.value, app.session().currentToken() != null)
        }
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

    companion object {
        const val ACTION_TICK = "com.rudnam.routine.widget.TICK"
        const val EXTRA_ITEM = "item"
        const val EXTRA_DAY = "day"
        const val EXTRA_DONE = "done"
        const val ROWS = 8
    }
}

/** Draws every Today widget from what the phone has. */
object WidgetUpdater {
    private val rows = listOf(R.id.row_0, R.id.row_1, R.id.row_2, R.id.row_3, R.id.row_4, R.id.row_5, R.id.row_6, R.id.row_7)
    private val ticks = listOf(R.id.tick_0, R.id.tick_1, R.id.tick_2, R.id.tick_3, R.id.tick_4, R.id.tick_5, R.id.tick_6, R.id.tick_7)
    private val names = listOf(R.id.name_0, R.id.name_1, R.id.name_2, R.id.name_3, R.id.name_4, R.id.name_5, R.id.name_6, R.id.name_7)

    fun update(context: Context, today: Today?, signedIn: Boolean) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
        if (ids.isEmpty()) return
        manager.updateAppWidget(ids, views(context, today, signedIn, LocalDateTime.now()))
    }

    internal fun views(context: Context, kept: Today?, signedIn: Boolean, now: LocalDateTime): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_today)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.header, open)
        rows.forEach { v.setViewVisibility(it, View.GONE) }
        v.setViewVisibility(R.id.footer, View.GONE)

        // A new day since the last fetch: the same routines, nothing ticked yet.
        val today = kept?.asOf(now)
        val routine = today?.currentAt(now)
        when {
            !signedIn || today == null -> {
                v.setTextViewText(R.id.title, context.getString(R.string.app_name))
                v.setTextViewText(R.id.count, "")
                footer(v, context.getString(if (signedIn) R.string.widget_empty else R.string.widget_signed_out))
                v.setOnClickPendingIntent(R.id.widget_root, open)
                return v
            }
            routine == null -> {
                v.setTextViewText(R.id.title, context.getString(R.string.app_name))
                v.setTextViewText(R.id.count, "")
                footer(v, context.getString(R.string.widget_empty))
                return v
            }
        }
        routine!!
        v.setTextViewText(R.id.title, routine.name)
        v.setTextViewText(R.id.count, if (routine.off) "" else "${routine.doneCount} / ${routine.items.size}")
        if (routine.off) {
            footer(v, context.getString(R.string.widget_not_today))
            return v
        }
        routine.items.take(TodayWidget.ROWS).forEachIndexed { i, item ->
            v.setViewVisibility(rows[i], View.VISIBLE)
            v.setTextViewText(names[i], item.name)
            v.setTextColor(names[i], context.getColor(if (item.done) R.color.widget_muted else R.color.widget_text))
            v.setImageViewResource(ticks[i], if (item.done) R.drawable.widget_tick_on else R.drawable.widget_tick_off)
            v.setContentDescription(rows[i], item.name + if (item.done) " ✓" else "")
            val tick = Intent(context, TodayWidget::class.java)
                .setAction(TodayWidget.ACTION_TICK)
                .putExtra(TodayWidget.EXTRA_ITEM, item.id)
                .putExtra(TodayWidget.EXTRA_DAY, today!!.day.toString())
                .putExtra(TodayWidget.EXTRA_DONE, !item.done)
            // One request code per item and state, so each row's intent is its own.
            val code = (item.id * 2 + if (item.done) 1 else 0).toInt()
            v.setOnClickPendingIntent(rows[i], PendingIntent.getBroadcast(context, code, tick, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        when {
            routine.finished -> footer(v, context.getString(R.string.widget_done, routine.name))
            routine.items.size > TodayWidget.ROWS -> footer(v, context.getString(R.string.widget_more, routine.items.size - TodayWidget.ROWS))
        }
        return v
    }

    private fun footer(v: RemoteViews, text: String) {
        v.setViewVisibility(R.id.footer, View.VISIBLE)
        v.setTextViewText(R.id.footer, text)
    }
}
