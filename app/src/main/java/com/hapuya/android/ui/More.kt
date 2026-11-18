package com.hapuya.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hapuya.android.BuildConfig
import com.hapuya.android.Graph
import com.hapuya.android.NoteAction
import com.hapuya.android.core.Fmt
import com.hapuya.android.exec.toLocal

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) { Column { content() } }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, detail: String, value: String = "", danger: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Line() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(g: Graph, calendarAllowed: Boolean, onOpen: (Any) -> Unit, onReplayWelcome: () -> Unit, modifier: Modifier = Modifier) {
    val receipts by g.store.receipts.collectAsState()
    val reminders by g.store.reminders.collectAsState()
    var wipe by remember { mutableStateOf(false) }
    var stored by remember { mutableStateOf(false) }
    var allActivity by remember { mutableStateOf(false) }
    val now = g.brain.now()

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section("Privacy") {
            SettingRow(HIcons.Shield, "Everything stays on this phone", "No account, no Hapuya servers. Your reminders are kept in an encrypted file only this app can open.")
            Line()
            SettingRow(HIcons.History, "What Hapuya stores", "${reminders.size} reminders · ${receipts.size} activity records", onClick = { stored = true })
            Line()
            SettingRow(HIcons.Block, "Delete all my data", "Removes every reminder and record from this phone", danger = true, onClick = { wipe = true })
        }

        Section("Permissions") {
            val notif = g.phone.notificationsOn()
            SettingRow(HIcons.Bell, "Notifications", if (notif) "Reminders can alert you" else "Off: reminders can't alert you. Tap to turn on.", if (notif) "On" else "Off", onClick = if (notif) null else ({ onOpen(NoteAction.NOTIFICATION_SETTINGS) }))
            Line()
            SettingRow(HIcons.Clock, "On-time alerts", if (g.scheduler.exact()) "Reminders arrive at the exact minute" else "Your phone may deliver reminders a few minutes late", if (g.scheduler.exact()) "On" else "Off")
            Line()
            SettingRow(HIcons.Event, "Calendar", if (calendarAllowed) "Hapuya adds events and reads the day you ask about" else "Asked the first time you add or list an event", if (calendarAllowed) "Allowed" else "Not yet")
        }

        Section("Appearance") {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(HIcons.Palette, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Text("Theme", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(10.dp))
                val options = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, (key, label) ->
                        SegmentedButton(selected = g.prefs.theme == key, onClick = { g.prefs.chooseTheme(key) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label) }
                    }
                }
            }
        }

        Section("Recent activity") {
            if (receipts.isEmpty()) SettingRow(HIcons.History, "Nothing yet", "Each thing Hapuya does for you is recorded here.")
            (if (allActivity) receipts.take(50) else receipts.take(5)).forEachIndexed { i, r ->
                if (i > 0) Line()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(r.headline, style = MaterialTheme.typography.titleSmall)
                        Text(r.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(Fmt.dateTime(r.time.toLocal(), now.toLocalDate()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (receipts.size > 5) TextButton(onClick = { allActivity = !allActivity }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(if (allActivity) "Show less" else "Show more") }
        }

        Section("About") {
            SettingRow(HIcons.Sparkle, "Hapuya", "Version ${BuildConfig.VERSION_NAME} · test build", "")
            Line()
            SettingRow(HIcons.Chat, "Show the welcome again", "", onClick = onReplayWelcome)
        }
        Spacer(Modifier.height(24.dp))
    }

    if (stored) AlertDialog(
        onDismissRequest = { stored = false },
        title = { Text("What Hapuya stores") },
        text = {
            Text(
                "On this phone only:\n\n" +
                    "• Your reminders: title, time and repeat.\n" +
                    "• An activity record of what Hapuya did, with the command you gave.\n" +
                    "• Your settings and, if you connect one, your AI's address. A key is kept encrypted.\n\n" +
                    "Calendar events live in your calendar, and alarms and timers in your Clock app.\n\n" +
                    "Hapuya has no account and no server, and nothing is sent anywhere unless you connect an online AI. Then only the words of a command are sent.",
            )
        },
        confirmButton = { TextButton(onClick = { stored = false }) { Text("OK") } },
    )
    if (wipe) AlertDialog(
        onDismissRequest = { wipe = false },
        title = { Text("Delete all your data?") },
        text = { Text("This removes ${reminders.size} reminders and all activity records from this phone, and cancels their alerts. It can't be undone. Calendar events, alarms and timers are not touched.") },
        confirmButton = {
            TextButton(onClick = {
                reminders.forEach { g.scheduler.cancel(it.id) }
                g.store.clearAll()
                g.session.clear()
                wipe = false
            }) { Text("Delete everything", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { wipe = false }) { Text("Keep my data") } },
    )
}
