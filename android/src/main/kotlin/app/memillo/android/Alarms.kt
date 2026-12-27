// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android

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
import androidx.core.content.edit
import androidx.core.net.toUri
import app.memillo.shared.Core
import app.memillo.shared.Session
import app.memillo.shared.remind.Alarm
import kotlinx.coroutines.launch

/**
 * Rings for the reminders, also when the app isn't running. Android wakes the app for the next one; it then
 * shows all that are due, and has itself woken for the one after.
 */
object Alarms {
    private const val CHANNEL = "reminders"
    const val DONE = "app.memillo.DONE"
    const val SNOOZE = "app.memillo.SNOOZE"
    const val REMINDER = "reminder"

    fun setUp(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun mayNotify(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Without this the reminders come, but maybe some minutes late. */
    fun mayBeExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun update(context: Context, core: Core) {
        val state = core.sync.state.value
        val signedIn = core.account.session.value != Session.None
        val manager = context.getSystemService(AlarmManager::class.java)
        val wake = PendingIntent.getBroadcast(context, 0, Intent(context, AlarmReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val next = if (signedIn) core.reminders.next(state, 1).firstOrNull() else null
        when {
            next == null -> manager.cancel(wake)
            mayBeExact(context) -> manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.time, wake)
            else -> manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.time, wake)
        }
        show(context, if (signedIn) core.reminders.due(state) else emptyList())
    }

    /** Shows those that weren't yet, and takes away the ones dealt with here or on another device. */
    private fun show(context: Context, due: List<Alarm>) {
        val manager = NotificationManagerCompat.from(context)
        val ids = due.mapTo(HashSet()) { it.id }
        for (old in manager.activeNotifications) if (old.tag != null && old.tag !in ids) manager.cancel(old.tag, old.id)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || !mayNotify(context)
        ) return
        // What the user swiped away doesn't come back, unless it's for another time.
        val preferences = context.getSharedPreferences("alarms", Context.MODE_PRIVATE)
        val shown = preferences.getStringSet("shown", null).orEmpty()
        val now = due.mapTo(HashSet()) { "${it.id} ${it.time}" }
        for (alarm in due) if ("${alarm.id} ${alarm.time}" !in shown) manager.notify(alarm.id, 0, notification(context, alarm))
        if (now != shown) preferences.edit { putStringSet("shown", now) }
    }

    private fun notification(context: Context, alarm: Alarm) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(context.getColor(R.color.brand))
        .setContentTitle(alarm.title.ifEmpty { context.getString(R.string.reminder) })
        .setContentText(alarm.text.ifEmpty { null })
        .setWhen(alarm.time)
        .setShowWhen(true)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(context, 0, MainActivity.toNote(context, alarm.note), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .addAction(0, context.getString(R.string.done), answer(context, DONE, alarm))
        .addAction(0, context.getString(R.string.snooze_hour), answer(context, SNOOZE, alarm))
        .build()

    private fun answer(context: Context, action: String, alarm: Alarm): PendingIntent {
        // The address tells one reminder's from another's.
        val intent = Intent(action, "memillo://reminder/${alarm.id}".toUri(), context, AlarmReceiver::class.java).putExtra(REMINDER, alarm.id)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

/** A reminder's time has come, a button on one was tapped, or the phone has started and forgotten what to wake the app for. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.memillo
        val pending = goAsync()
        app.scope.launch {
            try {
                val core = app.core()
                val id = intent.getStringExtra(Alarms.REMINDER)
                if (id != null) {
                    if (intent.action == Alarms.DONE) core.reminders.done(id) else if (intent.action == Alarms.SNOOZE) core.reminders.snooze(id)
                }
                app.settle()
            } finally {
                pending.finish()
            }
        }
    }
}
