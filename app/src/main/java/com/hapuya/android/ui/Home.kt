package com.hapuya.android.ui

import com.hapuya.android.core.t
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hapuya.android.DeleteCard
import com.hapuya.android.Graph
import com.hapuya.android.How
import com.hapuya.android.Item
import com.hapuya.android.ListCard
import com.hapuya.android.Note
import com.hapuya.android.Open
import com.hapuya.android.PlanCard
import com.hapuya.android.Question
import com.hapuya.android.Session
import com.hapuya.android.Status
import com.hapuya.android.Thinking
import com.hapuya.android.Tone
import com.hapuya.android.UserSaid
import com.hapuya.android.core.Fmt
import com.hapuya.android.core.Kind
import com.hapuya.android.core.Plan
import com.hapuya.android.exec.toLocal
import java.time.LocalDateTime
import java.time.LocalTime

private data class Example(val icon: ImageVector, val text: String)

private val EXAMPLES = listOf(
    Example(HIcons.Bell, "Remind me tomorrow at 9 to call Mum"),
    Example(HIcons.Event, "Add lunch with Tobi on Friday at 1pm"),
    Example(HIcons.Repeat, "Remind me every Monday at 8am to plan the week"),
    Example(HIcons.Alarm, "Set an alarm for 6:30am"),
    Example(HIcons.Timer, "Set a timer for 12 minutes"),
    Example(HIcons.Clock, "What's on my calendar tomorrow?"),
)

fun kindIcon(k: Kind) = when (k) { Kind.REMINDER -> HIcons.Bell; Kind.EVENT -> HIcons.Event; Kind.ALARM -> HIcons.Alarm; Kind.TIMER -> HIcons.Timer; Kind.REPLY -> HIcons.Chat }
fun kindName(k: Kind) = when (k) { Kind.REMINDER -> t("Reminder"); Kind.EVENT -> t("Calendar event"); Kind.ALARM -> t("Alarm"); Kind.TIMER -> t("Timer"); Kind.REPLY -> t("Reply") }

@Composable
fun HomeScreen(g: Graph, voice: Boolean, onMic: () -> Unit, onOpen: (Any) -> Unit, modifier: Modifier = Modifier) {
    val s = g.session
    val listState = rememberLazyListState()
    var text by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(s.feed.size, s.feed.lastOrNull()) { if (s.feed.isNotEmpty()) listState.animateScrollToItem(s.feed.size - 1) }

    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (s.feed.isEmpty()) Welcome(g, onSend = { s.submit(it) }, onOpen = onOpen)
            else LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().testTag("feed"),
            ) {
                items(s.feed, key = { it.id }) { item -> FeedItem(item, g, onOpen, Modifier.animateItem()) }
            }
        }
        AnimatedVisibility(s.waitingForApp != null) {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        t("Waiting for the AI app's answer. In that app, copy or share its reply back to Hapuya."),
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    TextButton(onClick = { s.cancelWaiting() }) { Text(t("Stop")) }
                }
            }
        }
        InputBar(
            text = text,
            onText = { v ->
                // The keyboard's Send / Enter key types a new line: treat it as Send.
                if ('\n' in v) {
                    val t = v.replace("\n", " ").trim()
                    if (t.isNotEmpty() && !s.busy) { s.submit(t); text = "" } else text = t
                } else text = v
            },
            busy = s.busy, voice = voice, onMic = onMic,
            hint = if ((s.feed.lastOrNull() as? Question)?.answered == null && s.feed.lastOrNull() is Question) t("Type your answer…") else t("Ask %s to…").replace("%s", g.prefs.name),
            onSend = { s.submit(text); text = "" },
        )
    }
}

@Composable
private fun Welcome(g: Graph, onSend: (String) -> Unit, onOpen: (Any) -> Unit) {
    val now = g.brain.now()
    val reminders by g.store.reminders.collectAsState()
    val nowMs = now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val next = reminders.filter { !it.done && it.at >= nowMs - 60_000 }.minByOrNull { it.at }
    val messages by g.store.messages.collectAsState()
    val brief = remember(reminders, messages, now.hour) { com.hapuya.android.exec.Brief.build(g, now) }
    var batteryDialog by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (batteryDialog) BatteryDialog(
        onOpen = { com.hapuya.android.exec.Battery.open(ctx); g.prefs.setBatteryTipDone(); batteryDialog = false },
        onDismiss = { g.prefs.setBatteryTipDone(); batteryDialog = false },
    )
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
                Text(
                    when (now.hour) { in 5..11 -> t("Good morning"); in 12..16 -> t("Good afternoon"); in 17..21 -> t("Good evening"); else -> t("Hello") },
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(if (g.prefs.name == "Hapuya") t("What can I take off your hands?") else t("It's %s. What can I take off your hands?").replace("%s", g.prefs.name), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!g.phone.notificationsOn()) item {
            Banner(HIcons.Bell, t("Notifications are off"), t("Reminders can't alert you until you turn them on."), t("Turn on")) { onOpen(com.hapuya.android.NoteAction.NOTIFICATION_SETTINGS) }
        }
        // PRD F2: on phones that stop background apps, offer the battery steps once there is a reminder to protect.
        else if (reminders.any { !it.done } && !g.prefs.batteryTipDone && !g.phone.batteryOk()) item {
            Banner(HIcons.Bolt, t("Keep reminders on time"), t("This phone may stop Hapuya in the background. It takes a minute to fix."), t("Show me")) { batteryDialog = true }
        }
        if (next != null && brief.empty) item {
            Card(
                onClick = { onOpen(Open.Upcoming) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("NEXT UP"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                        Text(next.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(Fmt.dateTime(next.at.toLocal(), now.toLocalDate()), Fmt.away(next.at.toLocal(), now)).filter(String::isNotBlank).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Icon(HIcons.Bell, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
        if (!brief.empty) {
            item(key = "today") { TodayCard(brief, now, onOpen) }
            item(key = "ad") { AdSlot(g) }
        }
        item { Text(t("Try one of these"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp)) }
        items(EXAMPLES, key = { it.text }) { e ->
            Card(
                onClick = { onSend(e.text) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(e.icon)
                    Spacer(Modifier.width(14.dp))
                    Text("“${e.text}”", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(HIcons.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("Works offline. Nothing happens until you confirm."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** PRD F6: the day at a glance, at the top of Home. */
@Composable
private fun TodayCard(b: com.hapuya.android.exec.Brief, now: LocalDateTime, onOpen: (Any) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth().testTag("today")) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${t("Today").uppercase(com.hapuya.android.core.I18n.locale)} · ${Fmt.longDay(b.day).uppercase(com.hapuya.android.core.I18n.locale)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            }
            Text(b.summary(now), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
            // Events and reminders in one timeline, in time order.
            val timeline = b.events.map { e -> Triple(if (e.allDay) e.begin.toLocalDate().atStartOfDay() else e.begin, HIcons.Event, e.title to (if (e.allDay) t("all day") else Fmt.time(e.begin.toLocalTime()))) } +
                b.dueToday.map { r -> Triple(r.at.toLocal(), HIcons.Bell, r.title to Fmt.time(r.at.toLocal().toLocalTime())) }
            timeline.sortedBy { it.first }.take(5).forEach { (_, icon, t) -> DetailLine(icon, t.first, t.second) }
            if (b.overdue.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(Open.Upcoming) }) {
                DetailLine(Icons.Filled.Warning, t("%s overdue").replace("%s", "${b.overdue.size}"), b.overdue.first().title)
            }
            if (b.unreadChats.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(com.hapuya.android.NoteAction.OPEN_INBOX) }) {
                DetailLine(HIcons.Chat, (if (b.unreadChats.size == 1) t("1 unread chat") else t("%s unread chats")).replace("%s", "${b.unreadChats.size}"), b.unreadChats.take(3).joinToString())
            }
            if (b.followUps.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(com.hapuya.android.NoteAction.OPEN_INBOX) }.testTag("follow-ups")) {
                DetailLine(HIcons.Send, t("To follow up"), b.followUps.take(3).joinToString())
            }
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, bg: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun Banner(icon: ImageVector, title: String, detail: String, action: String, onAction: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun InputBar(text: String, onText: (String) -> Unit, busy: Boolean, voice: Boolean, onMic: () -> Unit, hint: String, onSend: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            TextField(
                value = text, onValueChange = onText,
                placeholder = { Text(hint) },
                maxLines = 4,
                shape = RoundedCornerShape(26.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (text.isNotBlank() && !busy) onSend() }),
                modifier = Modifier.weight(1f).testTag("input"),
            )
            Spacer(Modifier.width(8.dp))
            val showMic = text.isBlank() && voice
            FilledIconButton(
                onClick = { if (showMic) onMic() else onSend() },
                enabled = !busy && (showMic || text.isNotBlank()),
                modifier = Modifier.size(52.dp).testTag(if (showMic) "mic" else "send"),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Icon(if (showMic) HIcons.Mic else HIcons.Send, if (showMic) t("Speak") else t("Send"))
            }
        }
    }
}

@Composable
private fun FeedItem(item: Item, g: Graph, onOpen: (Any) -> Unit, modifier: Modifier) {
    val s = g.session
    when (item) {
        is UserSaid -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp), modifier = Modifier.widthIn(max = 300.dp)) {
                Text(item.text, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
        is Thinking -> Row(modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(t(item.label), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        is PlanCard -> PlanView(item, s, g.brain.now(), onOpen, modifier)
        is Question -> QuestionView(item, s, g.brain.now(), modifier)
        is Note -> NoteView(item, s, modifier)
        is ListCard -> ListView(item, onOpen, modifier)
        is DeleteCard -> DeleteView(item, s, g.brain.now(), modifier)
    }
}

@Composable
private fun HapuyaCard(modifier: Modifier, container: Color = MaterialTheme.colorScheme.surfaceContainerLow, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp),
        modifier = modifier.fillMaxWidth().animateContentSize(),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun DetailLine(icon: ImageVector, text: String, sub: String = "") {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (sub.isNotBlank()) Text("  ·  $sub", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanView(c: PlanCard, s: Session, now: LocalDateTime, onOpen: (Any) -> Unit, modifier: Modifier) {
    val p = c.plan
    val haptic = LocalHapticFeedback.current
    var editing by remember { mutableStateOf(false) }
    val done = c.status == Status.DONE
    val needsYou = done && c.done?.needsYou == true
    val faded = c.status == Status.CANCELLED || c.status == Status.UNDONE
    HapuyaCard(modifier.alpha(if (faded) 0.55f else 1f).testTag("plan"), when { needsYou -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f); done -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f); else -> MaterialTheme.colorScheme.surfaceContainerLow }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                needsYou -> IconBadge(Icons.Filled.Warning, MaterialTheme.colorScheme.onTertiary, MaterialTheme.colorScheme.tertiary)
                done -> IconBadge(Icons.Filled.Check, MaterialTheme.colorScheme.onPrimary, MaterialTheme.colorScheme.primary)
                c.status == Status.FAILED -> IconBadge(Icons.Filled.Warning, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                else -> IconBadge(kindIcon(p.kind))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (c.status) {
                        Status.DONE -> (if (needsYou) t("Needs you · ") else "") + (c.done?.headline?.let { t(it) } ?: t("Done"))
                        Status.FAILED -> t("Failed")
                        Status.CANCELLED -> t("Cancelled")
                        Status.UNDONE -> t("Undone")
                        else -> kindName(p.kind)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = when { needsYou -> MaterialTheme.colorScheme.tertiary; c.status == Status.FAILED -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.primary },
                    modifier = Modifier.testTag("plan-status"),
                )
                Text(p.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(6.dp))
        p.at?.let { DetailLine(HIcons.Clock, Fmt.dateTime(it, now.toLocalDate()), if (done || faded) "" else Fmt.away(it, now)) }
        p.day?.let { DetailLine(HIcons.Clock, Fmt.day(it, now.toLocalDate()), t("all day")) }
        if (p.rrule.isNotBlank()) DetailLine(HIcons.Repeat, Fmt.repeats(p.rrule))
        if (p.kind == Kind.TIMER && p.minutes != null) DetailLine(HIcons.Timer, Fmt.length(p.minutes))
        if (p.kind == Kind.REPLY) DetailLine(HIcons.Chat, "To ${p.to}", p.app)
        if (p.kind == Kind.EVENT && p.at != null) DetailLine(HIcons.Timer, Fmt.length(p.minutes ?: 60.0))

        when (c.status) {
            Status.PENDING, Status.FAILED, Status.WORKING -> {
                if (c.error.isNotBlank()) Text(c.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                if (p.kind == Kind.ALARM && p.at != null && p.rrule.isBlank() && java.time.Duration.between(now, p.at).toHours() >= 24) {
                    Text(t("More than a day away, so Hapuya will alert you itself instead of the Clock app."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
                FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); s.confirm(c.id) },
                        enabled = c.status != Status.WORKING, modifier = Modifier.testTag("confirm"),
                    ) {
                        Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (c.status == Status.FAILED) t("Try again") else t("Confirm"))
                    }
                    FilledTonalButton(onClick = { editing = true }, enabled = c.status != Status.WORKING, modifier = Modifier.testTag("edit")) {
                        Icon(Icons.Filled.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Edit"))
                    }
                    TextButton(onClick = { s.cancel(c.id) }, enabled = c.status != Status.WORKING, modifier = Modifier.testTag("cancel")) { Text(t("Cancel")) }
                }
            }
            Status.DONE -> {
                c.done?.warning?.takeIf { it.isNotBlank() }?.let {
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(t(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    c.done?.fix?.let { f -> Button(onClick = { onOpen(f) }, modifier = Modifier.testTag("fix")) { Text(t(f.label)) } }
                    c.done?.open?.let { o ->
                        FilledTonalButton(onClick = { onOpen(o) }) {
                            Text(when (o) { is Open.Alarms, is Open.Timers -> t("Open Clock"); is Open.Event -> t("Open in Calendar"); is Open.Upcoming -> t("See Upcoming") })
                        }
                    }
                    if (c.done?.undo != null) OutlinedButton(onClick = { s.undo(c.id) }, modifier = Modifier.testTag("undo")) {
                        Icon(HIcons.Undo, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Undo"))
                    }
                }
            }
            else -> {}
        }
        HowLine(c.how)
    }
    if (editing) EditSheet(p, now, onSave = { s.edit(c.id, it); editing = false }, onDismiss = { editing = false })
}

@Composable
private fun HowLine(how: How?) {
    if (how == null) return
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 8.dp)) {
        Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (how.engine == "On-phone rules") HIcons.Rules else HIcons.Sparkle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (how.engine == "On-phone rules") t("Understood by Hapuya, on this phone") else "Understood with ${how.engine}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(open) {
            Column {
                Text(
                    if (how.engine == "On-phone rules") "Worked out on this phone in ${how.ms} ms. No AI and no internet were used."
                    else "${how.engine} labelled the command (${how.ms} ms). Hapuya's own rules then checked it and worked out the date.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (how.note.isNotBlank()) Text(how.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (how.aiSaid.isNotBlank()) Text("AI said: ${how.aiSaid.trim().take(160)}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionView(q: Question, s: Session, now: LocalDateTime, modifier: Modifier) {
    var picking by remember { mutableStateOf(false) }
    HapuyaCard(modifier.testTag("question")) {
        Text(t(q.ask.question), style = MaterialTheme.typography.titleMedium)
        if (q.answered == null) {
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                q.ask.options.forEach { o ->
                    SuggestionChip(
                        onClick = { if (o.pick) picking = true else s.answer(q.id, o) },
                        label = { Text(t(o.label)) },
                        icon = if (o.pick) ({ Icon(HIcons.Clock, null, Modifier.size(18.dp)) }) else null,
                    )
                }
            }
            Text(t("Or type your answer below."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (picking) {
        val kind = q.ask.draft?.kind
        val start = q.ask.draft?.at ?: now.plusHours(1).withMinute(0)
        PickDateTime(start, now, timeOnly = kind == Kind.ALARM, onPicked = { picking = false; s.picked(q.id, it) }, onDismiss = { picking = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteView(n: Note, s: Session, modifier: Modifier) {
    val (icon, tint) = when (n.tone) {
        Tone.BLOCKED -> HIcons.Block to MaterialTheme.colorScheme.error
        Tone.PROBLEM -> Icons.Filled.Warning to MaterialTheme.colorScheme.error
        Tone.INFO -> Icons.Filled.Info to MaterialTheme.colorScheme.primary
    }
    HapuyaCard(modifier.testTag("note")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, tint, tint.copy(alpha = 0.12f))
            Spacer(Modifier.width(12.dp))
            Text(t(n.title), style = MaterialTheme.typography.titleMedium)
        }
        Text(t(n.detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        if (n.actions.isNotEmpty()) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            n.actions.forEach { a -> FilledTonalButton(onClick = { s.act(n.id, a) }) { Text(t(a.label)) } }
        }
        HowLine(n.how)
    }
}

@Composable
private fun ListView(l: ListCard, onOpen: (Any) -> Unit, modifier: Modifier) {
    HapuyaCard(modifier.testTag("list")) {
        Text(t(l.title), style = MaterialTheme.typography.titleMedium)
        if (l.rows.isEmpty()) Text(t(l.empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        l.rows.take(8).forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(r.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (l.rows.size > 8) Text("and ${l.rows.size - 8} more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        l.open?.let { o -> if (l.rows.isNotEmpty()) TextButton(onClick = { onOpen(o) }) { Text(t("See all")) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeleteView(d: DeleteCard, s: Session, now: LocalDateTime, modifier: Modifier) {
    HapuyaCard(modifier.alpha(if (d.status == Status.CANCELLED) 0.55f else 1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Filled.Delete, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(when (d.status) { Status.DONE -> t("Reminder deleted"); Status.CANCELLED -> t("Kept"); else -> t("Delete this reminder?") }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                Text(d.reminder.title, style = MaterialTheme.typography.titleLarge)
            }
        }
        DetailLine(HIcons.Clock, Fmt.dateTime(d.reminder.at.toLocal(), now.toLocalDate()))
        if (d.status == Status.PENDING) FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { s.confirmDelete(d.id) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text(t("Delete")) }
            TextButton(onClick = { s.cancelDelete(d.id) }) { Text(t("Keep it")) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditSheet(plan: Plan, now: LocalDateTime, onSave: (Plan) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(plan.title) }
    var at by remember { mutableStateOf(plan.at) }
    var minutes by remember { mutableStateOf(plan.minutes?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty()) }
    var repeat by remember { mutableStateOf(plan.rrule) }
    var pick by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Edit ${kindName(plan.kind).lowercase()}", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                title, { title = it }, label = { Text(t("What")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("edit-title"),
            )
            if (plan.kind != Kind.TIMER && at != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { pick = "date" }, modifier = Modifier.weight(1f)) { Icon(HIcons.Event, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(Fmt.day(at!!.toLocalDate(), now.toLocalDate())) }
                OutlinedButton(onClick = { pick = "time" }, modifier = Modifier.weight(1f)) { Icon(HIcons.Clock, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(Fmt.time(at!!.toLocalTime())) }
            }
            if (plan.kind == Kind.TIMER || (plan.kind == Kind.EVENT && at != null)) OutlinedTextField(
                minutes, { v -> minutes = v.filter { it.isDigit() || it == '.' }.take(5) }, label = { Text(t("Length in minutes")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
            if (plan.kind == Kind.REMINDER || plan.kind == Kind.EVENT) {
                Text(t("Repeats"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val weekly = at?.dayOfWeek?.name?.take(2)?.let { "FREQ=WEEKLY;BYDAY=$it" } ?: "FREQ=WEEKLY"
                    listOf("" to t("Never"), "FREQ=DAILY" to t("Daily"), weekly to t("Weekly")).forEach { (rule, label) ->
                        val on = repeat == rule || (label == "Weekly" && repeat.startsWith("FREQ=WEEKLY") && repeat != "FREQ=DAILY")
                        if (on) Button(onClick = {}) { Text(label) } else OutlinedButton(onClick = { repeat = rule }) { Text(label) }
                    }
                }
                if (repeat.isNotBlank()) Text(Fmt.repeats(repeat), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(
                onClick = { onSave(plan.copy(title = title.trim().ifBlank { plan.title }, at = at, minutes = minutes.toDoubleOrNull()?.takeIf { it > 0 } ?: plan.minutes, rrule = repeat)) },
                modifier = Modifier.fillMaxWidth().testTag("edit-save"),
            ) { Text(t("Save changes")) }
        }
    }
    val cur = at
    if (pick == "date" && cur != null) PickDate(cur.toLocalDate(), now.toLocalDate(), onPicked = { at = it.atTime(cur.toLocalTime()); pick = "" }, onDismiss = { pick = "" })
    if (pick == "time" && cur != null) PickTime(cur.toLocalTime(), t("Pick a time"), onPicked = { t: LocalTime -> at = cur.toLocalDate().atTime(t); pick = "" }, onDismiss = { pick = "" })
}
