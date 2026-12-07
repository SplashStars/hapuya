package com.hapuya.android.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hapuya.android.Graph
import com.hapuya.android.NoteAction
import com.hapuya.android.Open
import com.hapuya.android.core.Fmt
import com.hapuya.android.core.t
import com.hapuya.android.data.Message
import com.hapuya.android.exec.Brief
import com.hapuya.android.exec.Meeting
import com.hapuya.android.exec.toLocal
import java.time.Duration
import java.time.LocalDateTime

private data class Quick(val icon: ImageVector, val label: String, val prefill: String)

private val QUICK = listOf(
    Quick(HIcons.Call, "Call", "Call "),
    Quick(HIcons.Chat, "WhatsApp", "WhatsApp "),
    Quick(HIcons.Send, "Text", "Text "),
    Quick(HIcons.Mail, "Email", "Email "),
    Quick(HIcons.Place, "Navigate", "Navigate to "),
    Quick(HIcons.Bell, "Remind me", "Remind me "),
    Quick(HIcons.Launch, "Open app", "Open "),
    Quick(HIcons.Sparkle, "Search", "Search for "),
)

private val TRY = listOf(
    HIcons.Chat to "WhatsApp Tobi I'm on my way",
    HIcons.Bell to "Remind me tomorrow at 9 to call Mum",
    HIcons.Place to "Find a pharmacy near me",
    HIcons.Event to "Add lunch with Tobi on Friday at 1pm",
    HIcons.Clock to "What's on my calendar tomorrow?",
    HIcons.Alarm to "Set an alarm for 6:30am",
)

/** Chats that wrote and still wait for an answer, newest first. */
internal fun waiting(messages: List<Message>): List<Message> = messages.filter { it.canReply && it.priority && !it.read }
    .groupBy { it.pkg to it.conversation }.mapNotNull { (_, ms) -> ms.maxByOrNull { it.time } }
    .sortedByDescending { it.time }.take(3)

/**
 * Home, before anything is asked: the assistant's desk. What matters right now (the next
 * meeting, people waiting), the day at a glance, and one-tap starts for everyday jobs.
 */
@Composable
internal fun AssistantHome(g: Graph, voice: Boolean, onMic: () -> Unit, onSend: (String) -> Unit, onPrefill: (String) -> Unit, onOpen: (Any) -> Unit) {
    val now = g.brain.now()
    val reminders by g.store.reminders.collectAsState()
    val messages by g.store.messages.collectAsState()
    val brief = remember(reminders, messages, now.hour) { Brief.build(g, now) }
    val meeting = remember(now.hour, now.minute / 5) {
        if (g.phone.hasCalendarAccess()) runCatching { g.phone.meetings(now.minusMinutes(10), now.toLocalDate().plusDays(1).atStartOfDay()) }.getOrDefault(emptyList())
            .firstOrNull { it.end > now } else null
    }
    val chats = remember(messages) { waiting(messages) }
    val nowMs = now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val next = reminders.filter { !it.done && it.at >= nowMs - 60_000 }.minByOrNull { it.at }
    var batteryDialog by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    if (batteryDialog) BatteryDialog(
        onOpen = { com.hapuya.android.exec.Battery.open(ctx); g.prefs.setBatteryTipDone(); batteryDialog = false },
        onDismiss = { g.prefs.setBatteryTipDone(); batteryDialog = false },
    )

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().testTag("assistant-home"),
    ) {
        item(key = "hero") { Hero(g, now, brief, voice, onMic) }
        if (!g.phone.notificationsOn()) item(key = "notif") {
            Banner(HIcons.Bell, t("Notifications are off"), t("Reminders can't alert you until you turn them on."), t("Turn on")) { onOpen(NoteAction.NOTIFICATION_SETTINGS) }
        } else if (reminders.any { !it.done } && !g.prefs.batteryTipDone && !g.phone.batteryOk()) item(key = "battery") {
            Banner(HIcons.Bolt, t("Keep reminders on time"), t("This phone may stop Hapuya in the background. It takes a minute to fix."), t("Show me")) { batteryDialog = true }
        }

        if (meeting != null || chats.isNotEmpty() || next != null) {
            item(key = "now-title") { Section(t("Right now")) }
            meeting?.let { m -> item(key = "meeting") { MeetingCard(m, now) } }
            if (meeting == null && next != null) item(key = "next") {
                ActionRow(
                    HIcons.Bell, next.title,
                    listOf(Fmt.dateTime(next.at.toLocal(), now.toLocalDate()), Fmt.away(next.at.toLocal(), now)).filter(String::isNotBlank).joinToString(" · "),
                ) { onOpen(Open.Upcoming) }
            }
            if (chats.isNotEmpty()) item(key = "waiting") { WaitingCard(chats, nowMs, onPrefill, onOpen) }
        } else if (!g.phone.hasNotificationAccess()) item(key = "connect") {
            Banner(HIcons.Chat, t("Let me watch your messages"), t("Turn on notification access and I'll track WhatsApp, SMS and other chats that need a reply."), t("Turn on")) { onOpen(NoteAction.NOTIFICATION_ACCESS) }
        }

        if (!brief.empty) item(key = "today") { TodayCardPublic(brief, now, onOpen, summary = false) }
        item(key = "ad") { AdSlot(g) }

        item(key = "quick-title") { Section(t("Do it for me")) }
        item(key = "quick") { QuickGrid(onPrefill) }

        item(key = "try-title") { Section(t("Try saying")) }
        TRY.forEach { (icon, text) ->
            item(key = "try-$text") {
                Surface(
                    onClick = { onSend(text) }, shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("“${t(text)}”", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        item(key = "privacy") {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(HIcons.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("Runs on your phone. Nothing is sent without your OK."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Section(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, start = 4.dp),
)

@Composable
private fun Hero(g: Graph, now: LocalDateTime, brief: Brief, voice: Boolean, onMic: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(cs.primary, cs.primary.copy(alpha = 0.82f), cs.tertiary)))
            .padding(20.dp).testTag("hero"),
    ) {
        Column {
            Text(Fmt.longDay(now.toLocalDate()).uppercase(com.hapuya.android.core.I18n.locale), style = MaterialTheme.typography.labelMedium, color = cs.onPrimary.copy(alpha = 0.8f))
            Spacer(Modifier.height(6.dp))
            Text(
                when (now.hour) { in 5..11 -> t("Good morning"); in 12..16 -> t("Good afternoon"); in 17..21 -> t("Good evening"); else -> t("Hello") },
                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold, color = cs.onPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (brief.empty) t("I'm %s, your phone assistant. Tell me what to do.").replace("%s", g.prefs.name) else brief.summary(now),
                style = MaterialTheme.typography.bodyLarge, color = cs.onPrimary.copy(alpha = 0.92f),
            )
            if (voice) {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onMic, modifier = Modifier.testTag("hero-mic"),
                    colors = ButtonDefaults.buttonColors(containerColor = cs.onPrimary, contentColor = cs.primary),
                ) {
                    Icon(HIcons.Mic, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(t("Tap and speak"))
                }
            }
        }
    }
}

@Composable
private fun MeetingCard(m: Meeting, now: LocalDateTime) {
    val ctx = LocalContext.current
    val started = m.begin <= now
    val mins = Duration.between(now, m.begin).toMinutes()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth().testTag("meeting")) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(HIcons.Event, MaterialTheme.colorScheme.onPrimary, MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (started) t("Happening now") else if (mins < 60) t("Next meeting · in %s min").replace("%s", "$mins") else t("Next meeting · %s").replace("%s", Fmt.time(m.begin.toLocalTime())),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    )
                    Text(m.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(
                        listOf(Fmt.time(m.begin.toLocalTime()) + "–" + Fmt.time(m.end.toLocalTime()), m.location.takeIf { it.isNotBlank() && m.link.isBlank() }).filterNotNull().joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (m.link.isNotBlank()) Button(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(m.link))) } }, modifier = Modifier.testTag("join")) {
                    Icon(HIcons.Launch, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Join"))
                }
                else if (m.location.isNotBlank()) Button(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(m.location)))) } }) {
                    Icon(HIcons.Place, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Directions"))
                }
                FilledTonalButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, m.id))) }
                }) { Text(t("Details")) }
            }
        }
    }
}

@Composable
private fun WaitingCard(chats: List<Message>, nowMs: Long, onPrefill: (String) -> Unit, onOpen: (Any) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth().testTag("waiting")) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                (if (chats.size == 1) t("1 chat waiting for you") else t("%s chats waiting for you")).replace("%s", "${chats.size}"),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            chats.forEach { m ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(NoteAction.OPEN_INBOX) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                        Text(m.conversation.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.conversation, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${m.app} · ${ago(nowMs - m.time)} · ${m.text}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { onPrefill("Reply to ${m.conversation}: ") }, modifier = Modifier.testTag("quick-reply")) { Text(t("Reply")) }
                }
            }
        }
    }
}

private fun ago(ms: Long): String {
    val m = ms / 60_000
    return when {
        m < 1 -> t("now")
        m < 60 -> t("%s min").replace("%s", "$m")
        m < 24 * 60 -> t("%s h").replace("%s", "${m / 60}")
        else -> t("%s d").replace("%s", "${m / 1440}")
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t("NEXT UP"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun QuickGrid(onPrefill: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QUICK.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { q ->
                    Surface(
                        onClick = { onPrefill(q.prefill) }, shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.weight(1f).testTag("quick-${q.label}"),
                    ) {
                        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            IconBadge(q.icon)
                            Spacer(Modifier.height(6.dp))
                            Text(t(q.label), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
