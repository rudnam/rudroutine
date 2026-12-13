package com.rudnam.routine.nudge

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rudnam.routine.MainActivity
import com.rudnam.routine.R
import com.rudnam.routine.app
import com.rudnam.routine.core.data.repository.Fetched
import com.rudnam.routine.core.model.DayRoutine
import com.rudnam.routine.core.model.Today
import com.rudnam.routine.core.model.onDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The reminders: one per routine with its reminder on, at the routine's
 * start, and only if it isn't done or set aside. Each is an alarm for its next time;
 * when it goes off, the phone syncs (the website or Claude may have ticked
 * it; offline, it goes by what it has) and stays quiet if it's done.
 * A notification already shown goes away once the routine is done.
 */
object Nudges {
    private const val CHANNEL = "reminders"
    const val EXTRA_ROUTINE = "routine"
    const val ACTION_NUDGE = "com.rudnam.routine.nudge.NUDGE"
    const val ACTION_NOT_TODAY = "com.rudnam.routine.nudge.NOT_TODAY"
    const val EXTRA_DAY = "day"

    /** Sets each routine's alarm for its next reminder time, and takes away reminders that are settled. */
    fun schedule(context: Context, today: Today?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val now = LocalDateTime.now()
        val known = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)
        val before = known.getStringSet(KEY_IDS, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        val routines = today?.routines.orEmpty()
        // Today's routines and the ones resting today (not on this day of the week): each reminds on its own days, at its start.
        val all = routines.map { Triple(it.id, if (it.nudgeAt != null) it.startsAt else null, it.weekdays) } +
            today?.resting.orEmpty().map { Triple(it.id, if (it.nudgeAt != null) it.startsAt else null, it.weekdays) }
        // Routines gone, or whose reminder was turned off: no alarm.
        (before - all.filter { it.second != null }.map { it.first }.toSet()).forEach { alarms.cancel(pending(context, it)) }
        for ((id, at, weekdays) in all) {
            if (at == null || today == null) continue
            // The next reminder time on a day it's on (the user's day, which starts at 04:00, not midnight).
            val next = (0L..7L).map { now.toLocalDate().plusDays(it).atTime(at) }
                .firstOrNull { it.isAfter(now) && onDay(weekdays, today.dayAt(it)) } ?: continue
            val millis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            // Inexact by a few minutes at most, and needs no special permission; fine for a nudge.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending(context, id))
        }
        for (r in routines) {
            // A reminder showing for a routine that's since been done or set aside goes.
            if (today != null && r.settled) NotificationManagerCompat.from(context).cancel(notificationId(r.id))
        }
        known.edit().putStringSet(KEY_IDS, all.filter { it.second != null }.map { it.first.toString() }.toSet()).apply()
    }

    fun cancelAll(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val known = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)
        known.getStringSet(KEY_IDS, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.forEach {
            alarms.cancel(pending(context, it))
            NotificationManagerCompat.from(context).cancel(notificationId(it))
        }
        known.edit().remove(KEY_IDS).apply()
    }

    private fun pending(context: Context, routineId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        routineId.toInt(),
        Intent(context, NudgeReceiver::class.java).setAction(ACTION_NUDGE).putExtra(EXTRA_ROUTINE, routineId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    internal fun notificationId(routineId: Long) = 1000 + routineId.toInt()

    /** Shows the reminder for [routine]: what's left, a tap to open the app, and "Not today". */
    internal fun show(context: Context, routine: DayRoutine, day: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.nudge_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.nudge_channel_detail)
                },
            )
        }
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notToday = PendingIntent.getBroadcast(
            context,
            routine.id.toInt() + 100_000,
            Intent(context, NudgeReceiver::class.java).setAction(ACTION_NOT_TODAY).putExtra(EXTRA_ROUTINE, routine.id).putExtra(EXTRA_DAY, day),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val left = routine.items.filter { !it.done }.joinToString(", ") { it.name }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.nudge_title, routine.name))
            .setContentText(context.getString(R.string.nudge_left, left))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, context.getString(R.string.nudge_not_today), notToday)
            .build()
        NotificationManagerCompat.from(context).notify(notificationId(routine.id), notification)
    }

    private const val KEY_IDS = "ids"
}

/** A reminder's alarm going off, or its "Not today". */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val routineId = intent.getLongExtra(Nudges.EXTRA_ROUTINE, 0)
        val app = context.app()
        if (app.session().currentToken() == null) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = app.routines()
                when (intent.action) {
                    Nudges.ACTION_NOT_TODAY -> {
                        val day = intent.getStringExtra(Nudges.EXTRA_DAY)?.let(java.time.LocalDate::parse) ?: return@launch
                        NotificationManagerCompat.from(context).cancel(Nudges.notificationId(routineId))
                        repo.setOff(day, routineId, true)
                    }
                    else -> {
                        // How it stands now, from the server; offline, from what the phone has (a new day: nothing done).
                        val today = (repo.refresh() as? Fetched.Done)?.value ?: repo.today.value?.asOf(LocalDateTime.now())
                        val routine = today?.routines?.firstOrNull { it.id == routineId }
                        if (today != null && routine != null && !routine.settled) Nudges.show(context, routine, today.day.toString())
                        // Tomorrow's: set again (the app sets it too when today changes).
                        Nudges.schedule(context, repo.today.value ?: today)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarms don't survive a restart, an app update or a clock change: set them again. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Nudges.schedule(context, context.app().routines().today.value)
    }
}
