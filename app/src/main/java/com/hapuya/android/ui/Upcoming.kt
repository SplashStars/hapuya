package com.hapuya.android.ui

import com.hapuya.android.core.t
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hapuya.android.Graph
import com.hapuya.android.core.Fmt
import com.hapuya.android.core.Kind
import com.hapuya.android.core.Plan
import com.hapuya.android.data.Reminder
import com.hapuya.android.exec.toLocal
import java.time.temporal.ChronoUnit

@Composable
fun UpcomingScreen(g: Graph, onNew: () -> Unit, modifier: Modifier = Modifier) {
    val all by g.store.reminders.collectAsState()
    val now = g.brain.now()
    val today = now.toLocalDate()
    var showDone by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Reminder?>(null) }
    var editing by remember { mutableStateOf<Reminder?>(null) }

    val active = all.filter { !it.done }
    val done = all.filter { it.done }.sortedByDescending { it.doneAt }
    fun group(r: Reminder): String {
        val at = r.at.toLocal()
        val days = ChronoUnit.DAYS.between(today, at.toLocalDate())
        return when {
            at < now && r.rrule.isBlank() -> "Overdue"
            days <= 0L -> "Today"
            days == 1L -> "Tomorrow"
            days < 7L -> "This week"
            else -> "Later"
        }
    }
    val groups = listOf("Overdue", "Today", "Tomorrow", "This week", "Later").mapNotNull { name -> active.filter { group(it) == name }.takeIf { it.isNotEmpty() }?.let { name to it } }

    Box(modifier.fillMaxSize()) {
        if (all.isEmpty()) EmptyState(HIcons.Bell, t("Nothing coming up"), t("Reminders you ask Hapuya to set will appear here, and Hapuya will alert you when they're due."))
        else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
            if (active.isEmpty()) item { Text(t("All done. Nothing waiting."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp)) }
            groups.forEach { (name, list) ->
                item(key = "h-$name") {
                    Text(
                        t(name).uppercase(com.hapuya.android.core.I18n.locale), style = MaterialTheme.typography.labelMedium,
                        color = if (name == "Overdue") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp, start = 4.dp),
                    )
                }
                items(list, key = { it.id }) { r ->
                    ReminderRow(r, g, overdue = name == "Overdue", onDone = { g.scheduler.done(r.id) }, onDelete = { deleting = r }, onEdit = { editing = r }, modifier = Modifier.animateItem())
                }
            }
            if (done.isNotEmpty()) {
                item(key = "done-head") {
                    TextButton(onClick = { showDone = !showDone }, modifier = Modifier.padding(top = 8.dp)) { Text(if (showDone) "Hide done (${done.size})" else "Show done (${done.size})") }
                }
                if (showDone) items(done.take(30), key = { it.id }) { r ->
                    ReminderRow(r, g, overdue = false, onDone = { g.scheduler.undone(r.id) }, onDelete = { deleting = r }, onEdit = {}, modifier = Modifier.animateItem())
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onNew, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(t("New")) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("new"),
        )
    }

    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(t("Delete this reminder?")) },
            text = { Text("“${r.title}” will be removed and won't alert you." + if (r.rrule.isNotBlank()) " This stops all its repeats." else "") },
            confirmButton = { TextButton(onClick = { g.scheduler.delete(r.id); g.store.log(t("Reminder deleted"), r.title, "", "You"); deleting = null }) { Text(t("Delete"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(t("Keep it")) } },
        )
    }
    editing?.let { r ->
        EditSheet(
            Plan(Kind.REMINDER, r.title, r.at.toLocal(), rrule = r.rrule), now,
            onSave = { p -> p.at?.let { g.scheduler.update(r.id, p.title, it, p.rrule) }; editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun ReminderRow(r: Reminder, g: Graph, overdue: Boolean, onDone: () -> Unit, onDelete: () -> Unit, onEdit: () -> Unit, modifier: Modifier) {
    val now = g.brain.now()
    val at = r.at.toLocal()
    Card(
        onClick = onEdit, enabled = !r.done,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow, disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            disabledContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier.fillMaxWidth().alpha(if (r.done) 0.6f else 1f),
    ) {
        Row(Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // The round tick: tap to mark done (or to bring a done one back).
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .then(if (r.done) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier.border(2.dp, if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline, CircleShape))
                    .clickable(onClick = onDone).testTag("tick"),
                contentAlignment = Alignment.Center,
            ) { if (r.done) Icon(Icons.Filled.Check, t("Mark not done"), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = if (r.done) TextDecoration.LineThrough else null)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOf(
                            Fmt.dateTime(at, now.toLocalDate()),
                            if (r.snoozeUntil > 0) "snoozed to ${Fmt.time(r.snoozeUntil.toLocal().toLocalTime())}" else if (!r.done) Fmt.away(at, now) else "",
                        ).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (r.rrule.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(HIcons.Repeat, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(Fmt.repeats(r.rrule), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, t("Delete"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(20.dp)); Button(onClick = onAction) { Text(action) } }
    }
}
