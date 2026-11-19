package com.hapuya.android.exec

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import com.hapuya.android.R
import com.hapuya.android.core.Fmt
import com.hapuya.android.core.Recurrence

/**
 * Reminders after a restart, before the first unlock (Android "Direct Boot").
 *
 * Hapuya's main store is encrypted with a key that only opens after the user unlocks.
 * Found on the S22+ (18 Nov 2026): a reminder due while the phone sat locked after a
 * restart only arrived at the next unlock. So each armed reminder also keeps a small
 * copy here, in device-protected storage (encrypted by the phone, readable before
 * unlock): its id, alert time, title and repeat rule — what the lock screen shows anyway.
 * Before unlock, alarms are set and shown from this copy; after unlock the main store
 * catches up with what fired, so nothing alerts twice.
 */
object LockedBoot {
    private fun prefs(ctx: Context) =
        ctx.createDeviceProtectedStorageContext().getSharedPreferences("lockscreen_reminders", Context.MODE_PRIVATE)

    fun unlocked(ctx: Context) = ctx.getSystemService(UserManager::class.java).isUserUnlocked

    fun put(ctx: Context, id: Long, at: Long, title: String, rrule: String) =
        prefs(ctx).edit().putString("a$id", "$at|$rrule|$title").apply()

    fun remove(ctx: Context, id: Long) = prefs(ctx).edit().remove("a$id").apply()

    fun clear(ctx: Context) = prefs(ctx).edit().clear().apply()

    /** Reminders that alerted while locked, by id, with the time they alerted. Cleared once read. */
    fun takeFired(ctx: Context): Map<Long, Long> {
        val p = prefs(ctx)
        val out = p.all.filterKeys { it.startsWith("f") }.mapNotNull { (k, v) -> k.drop(1).toLongOrNull()?.let { it to ((v as? Long) ?: 0L) } }.toMap()
        p.edit().apply { out.keys.forEach { remove("f$it") } }.apply()
        return out
    }

    private fun entry(ctx: Context, id: Long): Triple<Long, String, String>? {
        val v = prefs(ctx).getString("a$id", null) ?: return null
        val parts = v.split('|', limit = 3)
        val at = parts.getOrNull(0)?.toLongOrNull() ?: return null
        return Triple(at, parts.getOrElse(1) { "" }, parts.getOrElse(2) { "Reminder" })
    }

    private fun pending(ctx: Context, id: Long) = PendingIntent.getBroadcast(
        ctx, id.hashCode(),
        Intent(ctx, ReminderReceiver::class.java).setAction(ReminderReceiver.FIRE).setData(Uri.parse("hapuya://reminder/$id")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun arm(ctx: Context, id: Long, at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        // Missed while the phone was off: alert now rather than never.
        val t = if (at <= now) now + 2_000 else at
        runCatching { am.setAlarmClock(AlarmManager.AlarmClockInfo(t, null), pending(ctx, id)) }
            .onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pending(ctx, id)) }
    }

    /** After a restart, still locked: set every reminder's alarm again from the small copy. */
    fun armAll(ctx: Context) {
        prefs(ctx).all.keys.filter { it.startsWith("a") }.forEach { k ->
            val id = k.drop(1).toLongOrNull() ?: return@forEach
            entry(ctx, id)?.let { arm(ctx, id, it.first) }
        }
    }

    /** An alarm went off while locked: show it from the small copy and line up a repeat. */
    fun fire(ctx: Context, id: Long) {
        val (at, rrule, title) = entry(ctx, id) ?: return
        val now = System.currentTimeMillis()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(Scheduler.CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(
            id.hashCode(),
            Notification.Builder(ctx, Scheduler.CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_hapuya)
                .setColor(0xFF0B6B5D.toInt())
                .setContentTitle(title)
                .setContentText("Reminder · ${Fmt.time(at.toLocal().toLocalTime())}")
                .setCategory(Notification.CATEGORY_REMINDER)
                .setWhen(at).setShowWhen(true).setAutoCancel(true)
                .build(),
        )
        val e = prefs(ctx).edit().putLong("f$id", now)
        val next = if (rrule.isNotBlank()) Recurrence.next(rrule, at.toLocal(), now.toLocal())?.toMillis() else null
        if (next != null) { e.putString("a$id", "$next|$rrule|$title"); e.apply(); arm(ctx, id, next) } else { e.remove("a$id"); e.apply() }
    }
}
