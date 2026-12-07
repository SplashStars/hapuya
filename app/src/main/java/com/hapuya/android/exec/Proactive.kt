package com.hapuya.android.exec

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.hapuya.android.Graph
import com.hapuya.android.MainActivity
import com.hapuya.android.R
import com.hapuya.android.core.Fmt
import com.hapuya.android.core.t
import com.hapuya.android.data.Message
import com.hapuya.android.data.Receipt
import java.time.LocalDateTime

/** A calendar event with what's needed to join or get there. */
data class Meeting(val id: Long, val title: String, val begin: LocalDateTime, val end: LocalDateTime, val location: String, val link: String)

/** Video-call links in an event's description or location. */
val MEETING_LINK = Regex("""https?://(?:[\w-]+\.)*(?:meet\.google\.com|zoom\.us|zoom\.com|teams\.microsoft\.com|teams\.live\.com|webex\.com|whereby\.com|meet\.jit\.si)/[^\s<>"')]+""", RegexOption.IGNORE_CASE)

/**
 * Meeting alerts: a heads-up [lead] minutes before each timed event in the calendar,
 * with Join (video link) or Directions (place). One alarm at a time: the next meeting.
 */
object MeetingAlerts {
    private const val CHANNEL = "meetings"
    private const val ACTION = "com.hapuya.android.MEETING"

    /** The next meeting to alert about, and when. Pure, for tests. */
    fun next(meetings: List<Meeting>, now: LocalDateTime, lead: Int, alerted: Set<String>): Pair<Meeting, LocalDateTime>? =
        meetings.filter { it.begin > now && key(it) !in alerted }
            .sortedBy { it.begin }
            .firstOrNull()
            ?.let { m -> m to maxOf(m.begin.minusMinutes(lead.toLong()), now.plusSeconds(5)) }

    fun key(m: Meeting) = "${m.id}@${m.begin}"

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 4101, Intent(ctx, MeetingReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Sets the alarm for the next meeting (or clears it). Safe to call often. */
    fun schedule(ctx: Context, g: Graph = Graph.get(ctx), now: LocalDateTime = LocalDateTime.now()) {
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx)
        alarms.cancel(pi)
        val lead = g.store.rules.value.meetingAlert
        if (lead < 0 || !g.phone.hasCalendarAccess()) return
        val meetings = runCatching { g.phone.meetings(now, now.plusHours(36)) }.getOrDefault(emptyList())
        val (_, at) = next(meetings, now, lead, alerted(ctx)) ?: return
        runCatching { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toMillis(), pi) }
            .onFailure { alarms.setWindow(AlarmManager.RTC_WAKEUP, at.toMillis(), 60_000L, pi) }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("hapuya-proactive", Context.MODE_PRIVATE)
    private fun alerted(ctx: Context): Set<String> = prefs(ctx).getStringSet("alerted", emptySet()).orEmpty()

    fun fire(ctx: Context) {
        val g = Graph.get(ctx)
        val now = LocalDateTime.now()
        val lead = g.store.rules.value.meetingAlert
        if (lead >= 0 && g.phone.hasCalendarAccess()) {
            val meetings = runCatching { g.phone.meetings(now.minusMinutes(1), now.plusMinutes(lead + 2L)) }.getOrDefault(emptyList())
            val done = alerted(ctx).toMutableSet()
            for (m in meetings.filter { it.begin >= now.minusMinutes(1) && key(it) !in done }) {
                notify(ctx, m, now)
                done += key(m)
            }
            // Keep the list short: only keys of meetings still to come matter.
            prefs(ctx).edit().putStringSet("alerted", done.filter { k -> runCatching { LocalDateTime.parse(k.substringAfter('@')) > now.minusDays(1) }.getOrDefault(false) }.toSet()).apply()
        }
        schedule(ctx, g, now.plusSeconds(30))
    }

    private fun notify(ctx: Context, m: Meeting, now: LocalDateTime) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, t("Meeting alerts"), NotificationManager.IMPORTANCE_HIGH).apply {
            description = t("A heads-up before each meeting in your calendar")
        })
        val mins = java.time.Duration.between(now, m.begin).toMinutes().coerceAtLeast(0)
        val title = if (mins <= 1) t("Starting now: %s").replace("%s", m.title) else t("In %1 min: %2").replace("%1", "$mins").replace("%2", m.title)
        val text = listOf(Fmt.time(m.begin.toLocalTime()) + "–" + Fmt.time(m.end.toLocalTime()), m.location.takeIf { it.isNotBlank() && !MEETING_LINK.matches(it) }).filterNotNull().joinToString(" · ")
        val open = PendingIntent.getActivity(
            ctx, m.id.toInt(), Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "home").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_hapuya).setColor(0xFF0B6B5D.toInt())
            .setContentTitle(title).setContentText(text)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentIntent(open).setAutoCancel(true)
            .setTimeoutAfter(java.time.Duration.between(now, m.end).toMillis().coerceAtLeast(60_000))
        if (m.link.isNotBlank()) {
            val join = PendingIntent.getActivity(ctx, m.id.toInt() + 1, Intent(Intent.ACTION_VIEW, Uri.parse(m.link)), PendingIntent.FLAG_IMMUTABLE)
            b.addAction(Notification.Action.Builder(null, t("Join"), join).build())
        } else if (m.location.isNotBlank()) {
            val go = PendingIntent.getActivity(ctx, m.id.toInt() + 2, Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(m.location))), PendingIntent.FLAG_IMMUTABLE)
            b.addAction(Notification.Action.Builder(null, t("Directions"), go).build())
        }
        val cal = PendingIntent.getActivity(
            ctx, m.id.toInt() + 3,
            Intent(Intent.ACTION_VIEW, android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, m.id)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        b.addAction(Notification.Action.Builder(null, t("Details"), cal).build())
        nm.notify(("meeting-" + key(m)).hashCode(), b.build())
        Graph.get(ctx).store.log("Meeting alert", "${m.title} · ${Fmt.time(m.begin.toLocalTime())}", "", "Hapuya")
    }
}

class MeetingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { runCatching { MeetingAlerts.fire(context) } }
}

/**
 * Follow-ups: chats whose message has sat unanswered in the notification shade for a while.
 * Hapuya nudges once per message, in the daytime, with a Reply box right in the notification.
 */
object FollowUps {
    private const val CHANNEL = "follow-ups"
    private const val ACTION = "com.hapuya.android.FOLLOW_UPS"
    const val REPLY = "com.hapuya.android.FOLLOW_UP_REPLY"
    const val KEY_TEXT = "reply_text"
    /** How long a message waits before the nudge. */
    const val WAIT_MINUTES = 120L

    /**
     * The chats to nudge about. Pure, for tests. [active] = keys of notifications still on the
     * phone (null if unknown): a chat whose notification was opened or cleared isn't waiting.
     */
    fun due(messages: List<Message>, receipts: List<Receipt>, now: Long, active: Set<String>?, nudged: Set<String>, hour: Int): List<Message> {
        if (hour !in 8..20) return emptyList()
        val sent = receipts.filter { it.headline == "Sent" }
        return messages.filter { it.canReply && it.priority }
            .groupBy { it.pkg to it.conversation }
            .mapNotNull { (_, ms) -> ms.maxByOrNull { it.time } }
            .filter { m ->
                val age = now - m.time
                !m.read && age > WAIT_MINUTES * 60_000 && age < 36 * 3_600_000L &&
                    (active == null || m.key in active) &&
                    "${m.pkg}|${m.conversation}|${m.time}" !in nudged &&
                    sent.none { it.time >= m.time && it.detail.startsWith("To ${m.conversation} on") }
            }
            .sortedByDescending { it.time }
            .take(3)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("hapuya-proactive", Context.MODE_PRIVATE)

    /** An hourly, battery-friendly check. */
    fun schedule(ctx: Context) {
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 4102, Intent(ctx, FollowUpReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarms.cancel(pi)
        if (!Graph.get(ctx).store.rules.value.followUps) return
        alarms.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + AlarmManager.INTERVAL_HALF_HOUR, AlarmManager.INTERVAL_HOUR, pi)
    }

    fun check(ctx: Context) {
        val g = Graph.get(ctx)
        if (!g.store.rules.value.followUps) return
        val now = LocalDateTime.now()
        val nudged = prefs(ctx).getStringSet("nudged", emptySet()).orEmpty()
        val list = due(g.store.messages.value, g.store.receipts.value, now.toMillis(), com.hapuya.android.inbox.InboxService.activeKeys(), nudged, now.hour)
        if (list.isEmpty()) return
        for (m in list) notify(ctx, m, now)
        prefs(ctx).edit().putStringSet("nudged", (nudged + list.map { "${it.pkg}|${it.conversation}|${it.time}" }).toList().takeLast(200).toSet()).apply()
    }

    private fun notify(ctx: Context, m: Message, now: LocalDateTime) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, t("Follow-ups"), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = t("Chats still waiting for your reply")
        })
        val id = ("follow-" + m.pkg + m.conversation).hashCode()
        val hours = java.time.Duration.ofMillis(now.toMillis() - m.time).toHours()
        val open = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "inbox").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val replyIntent = Intent(ctx, FollowUpReplyReceiver::class.java).setAction(REPLY)
            .putExtra("key", m.key).putExtra("pkg", m.pkg).putExtra("conversation", m.conversation).putExtra("app", m.app).putExtra("id", id)
        val replyPi = PendingIntent.getBroadcast(ctx, id, replyIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val input = RemoteInput.Builder(KEY_TEXT).setLabel(t("Reply to %s").replace("%s", m.conversation)).build()
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_hapuya).setColor(0xFF0B6B5D.toInt())
            .setContentTitle(t("%s is waiting for your reply").replace("%s", m.conversation))
            .setContentText(t("%1 · %2 h ago").replace("%1", m.app).replace("%2", "$hours"))
            .setStyle(Notification.BigTextStyle().bigText(t("%1 · %2 h ago").replace("%1", m.app).replace("%2", "$hours") + "\n“" + m.text.take(200) + "”"))
            .setContentIntent(open).setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, t("Reply"), replyPi).addRemoteInput(input).build())
            .build()
        nm.notify(id, n)
    }
}

class FollowUpReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching { FollowUps.check(context) }
        runCatching { MeetingAlerts.schedule(context) }
    }
}

/** The user typed a reply in the follow-up notification: that typing and Send tap is the approval. */
class FollowUpReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(FollowUps.KEY_TEXT)?.toString()?.trim().orEmpty()
        val nm = context.getSystemService(NotificationManager::class.java)
        val id = intent.getIntExtra("id", 0)
        if (text.isEmpty()) { nm.cancel(id); return }
        val g = Graph.get(context)
        val key = intent.getStringExtra("key").orEmpty()
        val conv = intent.getStringExtra("conversation").orEmpty()
        val app = intent.getStringExtra("app").orEmpty()
        val ok = g.phone.reply(key, text)
        g.store.log(if (ok) "Sent" else "Failed", "To $conv on $app: “$text”", "", "You")
        if (ok) g.store.markRead(intent.getStringExtra("pkg").orEmpty(), conv)
        val done = Notification.Builder(context, "follow-ups")
            .setSmallIcon(R.drawable.ic_stat_hapuya).setColor(0xFF0B6B5D.toInt())
            .setContentTitle(if (ok) t("Sent to %s").replace("%s", conv) else t("Couldn't send to %s").replace("%s", conv))
            .setContentText(if (ok) "“$text”" else t("That chat's notification is gone. Reply in %s.").replace("%s", app))
            .setTimeoutAfter(if (ok) 4_000 else 60_000)
            .build()
        nm.notify(id, done)
    }
}
