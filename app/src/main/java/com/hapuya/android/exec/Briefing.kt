package com.hapuya.android.exec

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hapuya.android.Graph
import com.hapuya.android.MainActivity
import com.hapuya.android.R
import com.hapuya.android.core.Fmt
import com.hapuya.android.data.Message
import com.hapuya.android.data.Reminder
import com.hapuya.android.data.Rules
import java.time.LocalDate
import java.time.LocalDateTime

/** PRD F6: the day at a glance. Built on the phone from what Hapuya already holds. */
data class Brief(
    val day: LocalDate,
    val events: List<EventRow>,
    val dueToday: List<Reminder>,
    val overdue: List<Reminder>,
    val unreadChats: List<String>,
    val calendarAllowed: Boolean,
    /** Chats that wrote more than a day ago and haven't had a reply from Hapuya since. */
    val followUps: List<String> = emptyList(),
) {
    val empty get() = events.isEmpty() && dueToday.isEmpty() && overdue.isEmpty() && unreadChats.isEmpty() && followUps.isEmpty()

    /** "2 events, 3 reminders, 1 overdue, 4 unread chats" */
    fun counts(): String = listOfNotNull(
        events.size.takeIf { it > 0 }?.let { "$it event${if (it == 1) "" else "s"}" },
        dueToday.size.takeIf { it > 0 }?.let { "$it reminder${if (it == 1) "" else "s"}" },
        overdue.size.takeIf { it > 0 }?.let { "$it overdue" },
        unreadChats.size.takeIf { it > 0 }?.let { "$it unread chat${if (it == 1) "" else "s"}" },
        followUps.size.takeIf { it > 0 }?.let { "$it to follow up" },
    ).joinToString(", ").ifEmpty { "Nothing scheduled" }

    /** One plain sentence, written by rules (no AI needed), in the app's language. */
    fun summary(now: LocalDateTime): String {
        fun t(x: String) = com.hapuya.android.core.t(x)
        fun names(l: List<String>) = l.take(2).joinToString(t(" and ")) + if (l.size > 2) t(" and others") else ""
        val next = events.firstOrNull { it.allDay || it.begin >= now }
        val parts = buildList {
            if (next != null) add(if (next.allDay) t("%s is on today").replace("%s", next.title) else t("Next up: %1 at %2").replace("%1", next.title).replace("%2", Fmt.time(next.begin.toLocalTime())))
            if (overdue.isNotEmpty()) add((if (overdue.size == 1) t("1 reminder is overdue") else t("%s reminders are overdue")).replace("%s", "${overdue.size}"))
            if (unreadChats.isNotEmpty()) add(t("%s wrote to you").replace("%s", names(unreadChats)))
            if (followUps.isNotEmpty()) add(t("Still waiting for a reply: %s").replace("%s", names(followUps)))
        }
        if (parts.isEmpty()) return t("A clear day: nothing scheduled and nothing waiting.")
        // "9:30 a.m." already ends with a full stop: don't add a second one.
        return parts.joinToString(" ") { if (it.endsWith(".") || it.endsWith("。")) it else it + if (com.hapuya.android.core.I18n.lang.startsWith("zh")) "。" else "." }
    }

    companion object {
        fun build(g: Graph, now: LocalDateTime = g.brain.now()): Brief {
            val today = now.toLocalDate()
            val nowMs = now.toMillis()
            val active = g.store.reminders.value.filter { !it.done }
            val due = active.filter { it.at.toLocal().toLocalDate() == today && it.at >= nowMs }
            val overdue = active.filter { it.rrule.isBlank() && it.at < nowMs }
            val unread = g.store.messages.value.filter { !it.read && it.priority }.map(Message::conversation).distinct()
            val calendar = g.phone.hasCalendarAccess()
            val events = if (calendar) runCatching { g.phone.events(today) }.getOrDefault(emptyList()) else emptyList()
            // Follow-ups: the chat's latest message is over a day old and no reply was sent since.
            val sent = g.store.receipts.value.filter { it.headline == "Sent" }
            val followUps = g.store.messages.value.filter { it.canReply }.groupBy { it.pkg to it.conversation }
                .mapNotNull { (_, ms) -> ms.maxByOrNull { it.time } }
                .filter { last -> nowMs - last.time > 24 * 3_600_000L && sent.none { it.time >= last.time && it.detail.startsWith("To ${last.conversation} on") } }
                .map(Message::conversation).distinct()
            return Brief(today, events, due, overdue, unread, calendar, followUps)
        }
    }
}

/** Sets the two daily briefing alarms and shows the briefing notification. */
object BriefingSchedule {
    private const val CHANNEL = "briefing"
    private const val ACTION = "com.hapuya.android.BRIEFING"

    private fun pending(ctx: Context, which: String) = PendingIntent.getBroadcast(
        ctx, which.hashCode(), Intent(ctx, BriefingReceiver::class.java).setAction(ACTION).putExtra("which", which),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The next time [minutes] after midnight comes round, after [now]. */
    fun next(minutes: Int, now: LocalDateTime): LocalDateTime {
        val t = now.toLocalDate().atTime(minutes / 60, minutes % 60)
        return if (t > now) t else t.plusDays(1)
    }

    fun scheduleAll(ctx: Context, rules: Rules, now: LocalDateTime = LocalDateTime.now()) {
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        for ((which, mins) in listOf("morning" to rules.morning, "evening" to rules.evening)) {
            val pi = pending(ctx, which)
            alarms.cancel(pi)
            if (mins < 0) continue
            // A 10-minute window lets the phone batch it: a briefing doesn't need the exact minute.
            alarms.setWindow(AlarmManager.RTC_WAKEUP, next(mins, now).toMillis(), 10 * 60_000L, pi)
        }
    }

    fun notify(ctx: Context, which: String, brief: Brief, now: LocalDateTime) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Daily briefing", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Your morning and evening summary"
        })
        val open = PendingIntent.getActivity(
            ctx, 7, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "home").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (which == "morning") "Your morning briefing" else "Your evening briefing"
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_hapuya)
            .setColor(0xFF0B6B5D.toInt())
            .setContentTitle(title)
            .setContentText(brief.counts())
            .setStyle(Notification.BigTextStyle().bigText(brief.counts() + "\n" + brief.summary(now)))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm.notify(("briefing-$which").hashCode(), n)
    }
}

class BriefingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val g = Graph.get(context)
        val which = intent.getStringExtra("which") ?: "morning"
        val now = LocalDateTime.now()
        runCatching { BriefingSchedule.notify(context, which, Brief.build(g, now), now) }
        BriefingSchedule.scheduleAll(context, g.store.rules.value, now.plusMinutes(1))
    }
}
