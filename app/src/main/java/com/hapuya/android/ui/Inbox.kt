package com.hapuya.android.ui

import com.hapuya.android.core.t
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.hapuya.android.Graph
import com.hapuya.android.core.Fmt
import com.hapuya.android.data.Message
import com.hapuya.android.exec.toLocal
import kotlinx.coroutines.launch

/** One chat: all stored messages from one app and conversation, newest first. */
data class Chat(val pkg: String, val app: String, val name: String, val messages: List<Message>) {
    val last get() = messages.first()
    val unread get() = messages.count { !it.read }
    val priority get() = messages.any { it.priority }
    val replyTo get() = messages.firstOrNull { it.canReply }
}

fun chats(all: List<Message>): List<Chat> =
    all.groupBy { it.pkg to it.conversation }.map { (k, v) -> Chat(k.first, v.first().app, k.second, v.sortedByDescending { it.time }) }
        .sortedByDescending { it.last.time }

private val TEMPLATES = listOf("On my way", "Running 10 minutes late", "Can I call you back?", "Sounds good", "Thanks!")

@Composable
private fun AppIcon(pkg: String, size: Int = 44) {
    val ctx = LocalContext.current
    val bmp = remember(pkg) {
        runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
    }
    if (bmp != null) Image(bmp, null, Modifier.size(size.dp).clip(CircleShape))
    else Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(HIcons.Chat, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size((size / 2).dp))
    }
}

@Composable
fun InboxScreen(g: Graph, access: Boolean, onAllowAccess: () -> Unit, onRemind: (String) -> Unit, modifier: Modifier = Modifier) {
    val all by g.store.messages.collectAsState()
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }
    val list = chats(all)
    val now = g.brain.now()

    Box(modifier.fillMaxSize()) {
        when {
            !access -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    EmptyState(
                        HIcons.Chat, t("See your chats in one place"),
                        t("Allow notification access and Hapuya gathers your messages here, puts the important ones first, and lets you reply in a tap."),
                        t("Allow notification access"), onAllowAccess,
                    )
                }
                PrivacyNote(Modifier.padding(20.dp))
            }
            list.isEmpty() -> EmptyState(HIcons.Chat, t("No messages yet"), t("New chats from WhatsApp, Messages, Telegram and other apps will appear here as they arrive."))
            else -> LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp), modifier = Modifier.fillMaxSize().testTag("inbox")) {
                val (pri, other) = list.partition { it.priority }
                if (pri.isNotEmpty()) {
                    item(key = "h-pri") { Header(t("Priority")) }
                    items(pri, key = { "c-${it.pkg}-${it.name}" }) { c -> ChatRow(c, now) { open = c.pkg to c.name } }
                }
                if (other.isNotEmpty()) {
                    item(key = "h-other") { Header(t("Other")) }
                    items(other, key = { "c-${it.pkg}-${it.name}" }) { c -> ChatRow(c, now) { open = c.pkg to c.name } }
                }
                item(key = "ad") { AdSlot(g, Modifier.padding(vertical = 8.dp)) }
                item(key = "privacy") { PrivacyNote(Modifier.padding(12.dp)) }
            }
        }
    }
    open?.let { (pkg, name) ->
        val chat = list.firstOrNull { it.pkg == pkg && it.name == name }
        if (chat == null) open = null
        else ChatSheet(g, chat, onRemind = { open = null; onRemind(it) }, onDismiss = { open = null })
    }
}

@Composable
private fun Header(text: String) = Text(
    text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
)

@Composable
private fun PrivacyNote(modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        Icon(HIcons.Shield, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            t("Never read or kept: one-time codes, bank and payment alerts, authenticator, password and health apps. Messages stay on this phone for 7 days."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChatRow(c: Chat, now: java.time.LocalDateTime, onClick: () -> Unit) {
    val at = c.last.time.toLocal()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp).testTag("chat"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(c.pkg)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = if (c.unread > 0) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    if (at.toLocalDate() == now.toLocalDate()) Fmt.time(at.toLocalTime()) else Fmt.day(at.toLocalDate(), now.toLocalDate()),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (c.unread > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.last.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (c.unread > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                        Text("${c.unread}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
            Text(c.app, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatSheet(g: Graph, chat: Chat, onRemind: (String) -> Unit, onDismiss: () -> Unit) {
    val rules by g.store.rules.collectAsState()
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var drafting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var sentOk by remember { mutableStateOf<Boolean?>(null) }
    var confirmAuto by remember { mutableStateOf(false) }
    var confirmHide by remember { mutableStateOf(false) }
    val target = chat.replyTo
    val contactKey = "${chat.pkg}|${chat.name}"
    val canDraft = g.ai.onDevice() && chat.pkg !in rules.noDraftApps
    remember(chat.pkg, chat.name) { g.store.markRead(chat.pkg, chat.name); 0 }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(chat.pkg, 40)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(chat.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(chat.app, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Newest at the bottom, like a chat.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                chat.messages.take(6).reversed().forEach { m ->
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp), modifier = Modifier.widthIn(max = 320.dp)) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(m.text, style = MaterialTheme.typography.bodyLarge)
                            Text(Fmt.time(m.time.toLocal().toLocalTime()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            if (target == null) {
                Text("This app doesn't offer a reply button in its notification, so Hapuya can't answer here. Open ${chat.app} to reply.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TEMPLATES.forEach { t -> SuggestionChip(onClick = { text = t }, label = { Text(t) }) }
                    if (canDraft) SuggestionChip(
                        onClick = {
                            drafting = true; status = ""
                            scope.launch {
                                val lines = chat.messages.take(6).reversed().map { "${chat.name}: ${it.text}" }
                                runCatching { g.ai.draft(lines) }.onSuccess { text = it }.onFailure { status = t("The AI couldn't draft a reply right now.") }
                                drafting = false
                            }
                        },
                        enabled = !drafting,
                        icon = { if (drafting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(HIcons.Sparkle, null, Modifier.size(18.dp)) },
                        label = { Text(if (drafting) t("Drafting…") else t("Draft with AI")) },
                        modifier = Modifier.testTag("draft"),
                    )
                }
                OutlinedTextField(
                    text, { text = it; sentOk = null }, label = { Text("Reply to ${chat.name}") }, maxLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("reply-text"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            sentOk = g.session.replyFromInbox(target, text.trim())
                            if (sentOk == true) { status = "Sent to ${chat.name} on ${chat.app}."; text = "" }
                            else status = "Couldn't send: the chat's notification is gone. Open ${chat.app} to reply."
                        },
                        enabled = text.isNotBlank(), modifier = Modifier.testTag("send-reply"),
                    ) { Icon(HIcons.Send, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(t("Send")) }
                    Spacer(Modifier.width(12.dp))
                    Text("Sends through ${chat.app}'s own reply.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium,
                color = if (sentOk == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            OutlinedButton(onClick = { onRemind("Remind me to reply to ${chat.name}") }, modifier = Modifier.fillMaxWidth()) {
                Icon(HIcons.Bell, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(t("Remind me to reply"))
            }
            if (target != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Send without asking"), style = MaterialTheme.typography.titleSmall)
                    Text("When you tell Hapuya “Reply to ${chat.name}: …”, send it straight away.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = contactKey in rules.autoSend,
                    onCheckedChange = { on -> if (on) confirmAuto = true else g.store.setRules(rules.copy(autoSend = rules.autoSend - contactKey)) },
                    modifier = Modifier.testTag("auto-send"),
                )
            }
            TextButton(onClick = { confirmHide = true }) { Text("Stop reading ${chat.app}", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmAuto) AlertDialog(
        onDismissRequest = { confirmAuto = false },
        title = { Text("Send to ${chat.name} without asking?") },
        text = { Text("Replies you tell Hapuya to send to ${chat.name} will go straight away, with no Confirm tap. AI drafts still always wait for you. You can turn this off here at any time.") },
        confirmButton = { TextButton(onClick = { g.store.setRules(rules.copy(autoSend = rules.autoSend + contactKey)); confirmAuto = false }) { Text(t("Allow")) } },
        dismissButton = { TextButton(onClick = { confirmAuto = false }) { Text(t("Keep asking")) } },
    )
    if (confirmHide) AlertDialog(
        onDismissRequest = { confirmHide = false },
        title = { Text("Stop reading ${chat.app}?") },
        text = { Text("Hapuya will ignore ${chat.app}'s notifications from now on and delete the messages it kept from it. You can turn it back on in More.") },
        confirmButton = {
            TextButton(onClick = {
                g.store.setRules(rules.copy(excludedApps = rules.excludedApps + chat.pkg)); g.store.removeApp(chat.pkg); confirmHide = false; onDismiss()
            }) { Text(t("Stop reading"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmHide = false }) { Text(t("Cancel")) } },
    )
}
