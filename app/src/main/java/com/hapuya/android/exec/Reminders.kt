package com.hapuya.android.exec

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.hapuya.android.Graph
import com.hapuya.android.MainActivity
import com.hapuya.android.R
import com.hapuya.android.core.Fmt
import com.hapuya.android.core.Recurrence
import com.hapuya.android.data.Reminder
import com.hapuya.android.data.Store
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

fun Long.toLocal(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault())
fun LocalDateTime.toMillis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Sets and clears the phone alarms behind Hapuya's reminders. */
class Scheduler(private val ctx: Context, private val store: Store) {
    private val alarms get() = ctx.getSystemService(AlarmManager::class.java)

    private fun pending(id: Long, action: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT) = PendingIntent.getBroadcast(
        ctx, id.hashCode(),
        Intent(ctx, ReminderReceiver::class.java).setAction(action).setData(Uri.parse("hapuya://reminder/$id")),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    /** True when the phone lets Hapuya alert at the exact minute. */
    fun exact(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    fun schedule(r: Reminder) {
        // Only the pending alarm: the notification that just went up must stay (found on the S22+, 18 Nov).
        alarms.cancel(pending(r.id, ReminderReceiver.FIRE))
        LockedBoot.remove(ctx, r.id)
        if (r.done) return
        // A one-off that already alerted stays in the list as overdue; it doesn't ring again by itself.
        if (r.rrule.isBlank() && r.snoozeUntil == 0L && r.fired >= r.at) return
        val pi = pending(r.id, ReminderReceiver.FIRE)
        // An alarm-clock alarm: Android delivers it on time even when Hapuya hasn't been opened
        // since a restart (app standby) or the phone is idle. Plain exact alarms were held back
        // up to 24 h on the Android 10 emulator after a reboot (Gate 2 test, 18 Nov 2026).
        if (exact()) {
            val show = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "upcoming"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(r.alertAt, show), pi)
        } else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.alertAt, pi)
        // The small copy that lets it ring after a restart, before the first unlock.
        LockedBoot.put(ctx, r.id, r.alertAt, r.title, r.rrule)
    }

    /** True when the phone's alarm list holds this reminder's alert. */
    fun isScheduled(id: Long): Boolean = PendingIntent.getBroadcast(
        ctx, id.hashCode(),
        Intent(ctx, ReminderReceiver::class.java).setAction(ReminderReceiver.FIRE).setData(Uri.parse("hapuya://reminder/$id")),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) != null

    fun cancel(id: Long) {
        alarms.cancel(pending(id, ReminderReceiver.FIRE))
        LockedBoot.remove(ctx, id)
        ctx.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
    }

    /** After a restart, an update or a clock change: set every alarm again. */
    fun rescheduleAll() {
        // Catch up with reminders that alerted while the phone was locked after a restart.
        for ((id, t) in LockedBoot.takeFired(ctx)) {
            val r = store.reminder(id) ?: continue
            if (r.done) continue
            val next = if (r.rrule.isNotBlank()) Recurrence.next(r.rrule, r.at.toLocal(), t.toLocal())?.let { r.copy(at = it.toMillis(), fired = t, snoozeUntil = 0) }
            else null
            store.put(next ?: r.copy(fired = t, snoozeUntil = 0))
        }
        store.reminders.value.forEach(::schedule)
    }

    fun add(title: String, at: LocalDateTime, rrule: String): Reminder {
        val r = Reminder(store.newId(), title, at.toMillis(), rrule, created = System.currentTimeMillis())
        store.put(r)
        schedule(r)
        return r
    }

    /** The user changed a reminder's title, time or repeat. */
    fun update(id: Long, title: String, at: LocalDateTime, rrule: String) {
        val r = store.reminder(id) ?: return
        val u = r.copy(title = title, at = at.toMillis(), rrule = rrule, snoozeUntil = 0, fired = 0, done = false, doneAt = 0)
        store.put(u)
        schedule(u)
    }

    fun delete(id: Long) {
        cancel(id)
        store.remove(id)
    }

    /** Marks a one-off done. A repeating reminder keeps going; only its notification is cleared. */
    fun done(id: Long) {
        val r = store.reminder(id) ?: return
        ctx.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
        if (r.rrule.isNotBlank()) {
            if (r.snoozeUntil > 0) { store.put(r.copy(snoozeUntil = 0)); schedule(store.reminder(id)!!) }
            return
        }
        store.put(r.copy(done = true, doneAt = System.currentTimeMillis(), snoozeUntil = 0))
        alarms.cancel(pending(id, ReminderReceiver.FIRE))
    }

    fun undone(id: Long) {
        val r = store.reminder(id) ?: return
        val back = r.copy(done = false, doneAt = 0, fired = if (r.at > System.currentTimeMillis()) 0 else r.fired)
        store.put(back)
        schedule(back)
    }

    fun snooze(id: Long, minutes: Long = 10) {
        val r = store.reminder(id) ?: return
        val s = r.copy(snoozeUntil = System.currentTimeMillis() + minutes * 60_000, done = false)
        store.put(s)
        schedule(s)
        ctx.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
    }

    /** The alarm went off: show the notification and line up the next one. */
    fun fired(id: Long, nowMillis: Long = System.currentTimeMillis()) {
        val r = store.reminder(id) ?: return
        if (r.done) return
        notify(r)
        val next = when {
            r.snoozeUntil > 0 -> r.copy(snoozeUntil = 0, fired = nowMillis)
            r.rrule.isNotBlank() -> Recurrence.next(r.rrule, r.at.toLocal(), nowMillis.toLocal())?.let { r.copy(at = it.toMillis(), fired = nowMillis) }
                ?: r.copy(fired = nowMillis)
            else -> r.copy(fired = nowMillis)
        }
        store.put(next)
        schedule(next)
    }

    private fun notify(r: Reminder) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerts for reminders you asked Hapuya to set"
                enableVibration(true)
            },
        )
        val open = PendingIntent.getActivity(
            ctx, r.id.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "upcoming").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val due = r.at.toLocal()
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_hapuya)
            .setColor(0xFF0B6B5D.toInt())
            .setContentTitle(r.title)
            .setContentText(listOf("Reminder", Fmt.time(due.toLocalTime()), Fmt.repeats(r.rrule)).filter { it.isNotBlank() }.joinToString(" · "))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setShowWhen(true)
            .setWhen(r.at)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Done", pending(r.id, ReminderReceiver.DONE)).build())
            .addAction(Notification.Action.Builder(null, "Snooze 10 min", pending(r.id, ReminderReceiver.SNOOZE)).build())
            .build()
        nm.notify(r.id.hashCode(), n)
    }

    companion object { const val CHANNEL = "reminders" }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment?.toLongOrNull() ?: return
        // Before the first unlock the main store can't be opened: alert from the small copy.
        if (!LockedBoot.unlocked(context)) { if (intent.action == FIRE) LockedBoot.fire(context, id); return }
        val scheduler = Graph.get(context).scheduler
        when (intent.action) {
            FIRE -> scheduler.fired(id)
            DONE -> scheduler.done(id)
            SNOOZE -> scheduler.snooze(id)
        }
    }

    companion object {
        const val FIRE = "com.hapuya.android.REMINDER_FIRE"
        const val DONE = "com.hapuya.android.REMINDER_DONE"
        const val SNOOZE = "com.hapuya.android.REMINDER_SNOOZE"
    }
}

/** Alarms are lost when the phone restarts or the app updates; set them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!LockedBoot.unlocked(context)) { LockedBoot.armAll(context); return }
        val g = Graph.get(context)
        g.scheduler.rescheduleAll()
        BriefingSchedule.scheduleAll(context, g.store.rules.value)
        runCatching { MeetingAlerts.schedule(context, g); FollowUps.schedule(context) }
    }
}
