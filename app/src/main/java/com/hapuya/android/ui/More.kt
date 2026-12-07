package com.hapuya.android.ui

import com.hapuya.android.core.t
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hapuya.android.BuildConfig
import com.hapuya.android.Graph
import com.hapuya.android.NoteAction
import com.hapuya.android.core.Fmt
import com.hapuya.android.data.Rules
import com.hapuya.android.exec.BriefingSchedule
import com.hapuya.android.exec.toLocal
import java.time.LocalTime

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) { Column { content() } }
}

@Composable
private fun SettingRow(
    icon: ImageVector, title: String, detail: String, value: String = "", danger: Boolean = false,
    tag: String = "", onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        trailing?.invoke()
    }
}

@Composable
private fun Line() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

private fun timeOf(mins: Int) = Fmt.time(LocalTime.of(mins / 60, mins % 60))

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(
    g: Graph, calendarAllowed: Boolean, onOpen: (Any) -> Unit, onReplayWelcome: () -> Unit,
    onExport: () -> Unit = {}, modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val receipts by g.store.receipts.collectAsState()
    val reminders by g.store.reminders.collectAsState()
    val messages by g.store.messages.collectAsState()
    val rules by g.store.rules.collectAsState()
    var wipe by remember { mutableStateOf(false) }
    var stored by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var allActivity by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var choosingLanguage by remember { mutableStateOf(false) }
    var battery by remember { mutableStateOf(false) }
    val now = g.brain.now()
    fun setRules(r: Rules) {
        g.store.setRules(r)
        runCatching { BriefingSchedule.scheduleAll(ctx, r) }
        runCatching { com.hapuya.android.exec.MeetingAlerts.schedule(ctx, g); com.hapuya.android.exec.FollowUps.schedule(ctx) }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section(t("Your assistant")) {
            SettingRow(HIcons.Sparkle, t("Name"), t("Your assistant answers to “%s”. Say “%s, remind me…”").replace("%s", g.prefs.name), g.prefs.name, tag = "rename", onClick = { renaming = g.prefs.name })
            Line()
            SettingRow(
                HIcons.Mic, t("Use as my phone's assistant"),
                t("Hold the home or side button to talk to %s straight away. Pick Hapuya under “Digital assistant app”.").replace("%s", g.prefs.name),
                onClick = {
                    val i = android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(i) }.onFailure {
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                },
            )
        }

        Section(t("Ad-free plan")) {
            val adFree by g.billing.adFree.collectAsState()
            val offer by g.billing.offer.collectAsState()
            val activity = ctx as? android.app.Activity
            if (adFree) {
                SettingRow(HIcons.Sparkle, t("You're ad-free"), t("Thank you. Your plan renews through Google Play."), tag = "plan-on")
                Line()
                SettingRow(HIcons.Apps, t("Manage subscription"), t("Change or cancel in Google Play"), onClick = {
                    runCatching {
                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(
                            "https://play.google.com/store/account/subscriptions?sku=${com.hapuya.android.money.PlayBilling.PRODUCT}&package=${ctx.packageName}")))
                    }
                })
            } else {
                Column(Modifier.padding(16.dp).testTag("plan-offer")) {
                    val free = System.currentTimeMillis() < g.freeUntil
                    if (free) Text(
                        t("Your first 3 months are free, with no ads, until %s.").replace("%s", Fmt.longDay(java.time.Instant.ofEpochMilli(g.freeUntil).atZone(java.time.ZoneId.systemDefault()).toLocalDate())),
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("free-period"),
                    )
                    Text(
                        if (free) t("After that, Hapuya stays free with small ads in the inbox and Today card, or you can go ad-free.")
                        else t("Hapuya is free, with small ads in the inbox and Today card."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(t("The ad-free plan removes them. Nothing else changes: safety and privacy are never paid extras."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(12.dp))
                    when (val o = offer) {
                        is com.hapuya.android.money.Offer.Ready -> androidx.compose.material3.Button(
                            onClick = { activity?.let { g.billing.buy(it) } }, modifier = Modifier.fillMaxWidth().testTag("go-ad-free"),
                        ) { Text(t("Go ad-free · %s a year").replace("%s", o.price)) }
                        is com.hapuya.android.money.Offer.Unavailable -> Text(t(o.why), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        com.hapuya.android.money.Offer.Checking -> Text(t("Checking Google Play…"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Line()
                SettingRow(HIcons.History, t("Restore purchase"), t("Already paid on another phone? Hapuya checks Google Play."), tag = "restore", onClick = { g.billing.refresh() })
            }
            if (g.ads.privacyOptionsRequired && activity != null) {
                Line()
                SettingRow(HIcons.Shield, t("Ad privacy choices"), "", onClick = { g.ads.privacyOptions(activity) })
            }
        }

        Section(t("Privacy")) {
            SettingRow(HIcons.Shield, t("Everything stays on this phone"), t("No account, no Hapuya servers. Your data is kept in an encrypted file only this app can open."))
            Line()
            SettingRow(
                HIcons.Download, t("What leaves the phone"),
                t("Only these: ad requests on the free plan (never your messages, contacts or reminders), Google Play for the ad-free plan, and the AI model download if you choose it."),
            )
            Line()
            SettingRow(HIcons.History, t("What Hapuya stores"), "${reminders.size} reminders · ${messages.size} messages · ${receipts.size} activity records", onClick = { stored = true })
            Line()
            SettingRow(HIcons.Download, t("Export my data"), t("Save everything Hapuya holds as one readable file"), tag = "export", onClick = onExport)
            Line()
            SettingRow(HIcons.Block, t("Delete all my data"), t("Removes every reminder, message and record from this phone"), danger = true, onClick = { wipe = true })
        }

        Section(t("Daily briefing")) {
            for ((which, mins) in listOf("morning" to rules.morning, "evening" to rules.evening)) {
                if (which == "evening") Line()
                SettingRow(
                    HIcons.Clock, if (which == "morning") t("Morning briefing") else t("Evening briefing"),
                    if (mins >= 0) "Every day at ${timeOf(mins)} · tap to change" else t("Off"),
                    onClick = if (mins >= 0) ({ pickTime = which }) else null,
                    trailing = {
                        Switch(checked = mins >= 0, onCheckedChange = { on ->
                            val v = if (on) (if (which == "morning") 7 * 60 + 30 else 18 * 60 + 30) else -1
                            setRules(if (which == "morning") rules.copy(morning = v) else rules.copy(evening = v))
                        })
                    },
                )
            }
        }

        Section(t("Proactive help")) {
            val lead = rules.meetingAlert
            SettingRow(
                HIcons.Event, t("Meeting alerts"),
                if (lead >= 0) t("%s min before each meeting · tap to change").replace("%s", "$lead") else t("Off"),
                tag = "meeting-alerts",
                onClick = if (lead >= 0) ({ setRules(rules.copy(meetingAlert = when (lead) { 5 -> 10; 10 -> 15; 15 -> 30; else -> 5 })) }) else null,
                trailing = { Switch(checked = lead >= 0, onCheckedChange = { on -> setRules(rules.copy(meetingAlert = if (on) 10 else -1)) }, modifier = Modifier.testTag("meeting-switch")) },
            )
            Line()
            SettingRow(
                HIcons.Send, t("Follow-up nudges"),
                if (rules.followUps) t("A reminder when a chat waits over 2 hours, 8 am to 9 pm") else t("Off"),
                trailing = { Switch(checked = rules.followUps, onCheckedChange = { on -> setRules(rules.copy(followUps = on)) }, modifier = Modifier.testTag("followup-switch")) },
            )
            val people = rules.people.entries.sortedBy { it.key }
            if (people.isNotEmpty()) {
                Line()
                SettingRow(HIcons.Call, t("People I know"), t("Chosen by you from your contacts. Forget anyone at any time."))
                people.forEach { (k, v) ->
                    SettingRow(
                        if (k.startsWith("email:")) HIcons.Mail else HIcons.Call,
                        k.removePrefix("email:").replaceFirstChar { it.uppercase() }, v.replace('|', ' ').trim(),
                        trailing = { TextButton(onClick = { setRules(rules.copy(people = rules.people - k)) }) { Text(t("Forget")) } },
                    )
                }
            }
        }

        Section(t("Inbox")) {
            val access = g.phone.hasNotificationAccess()
            SettingRow(
                HIcons.Chat, t("Notification access"),
                if (access) t("Hapuya reads chats you allow and never keeps codes, bank, payment, password or health alerts") else t("Off: turn it on to see chats in the Inbox and reply"),
                if (access) t("On") else t("Off"), onClick = { onOpen(NoteAction.NOTIFICATION_ACCESS) },
            )
            // PRD F8: per app, what Hapuya may do. Defaults: read on, draft on; sending is per chat and off.
            val apps = (messages.map { it.pkg to it.app } + rules.excludedApps.map { pkg ->
                pkg to runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            }).distinctBy { it.first }.sortedBy { it.second.lowercase() }
            if (apps.isNotEmpty()) {
                Line()
                Text(t("What Hapuya may do, per app"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
                Text(t("Sending without asking is set per chat, in the chat itself, and is always off until you allow it."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                apps.forEach { (pkg, label) ->
                    val read = pkg !in rules.excludedApps
                    val draft = pkg !in rules.noDraftApps
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("app-$pkg")) {
                        Text(label, style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t("Read"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            androidx.compose.material3.Switch(read, { on ->
                                if (on) setRules(rules.copy(excludedApps = rules.excludedApps - pkg))
                                else { setRules(rules.copy(excludedApps = rules.excludedApps + pkg)); g.store.removeApp(pkg) }
                            }, modifier = Modifier.testTag("read-$pkg"))
                            Spacer(Modifier.width(16.dp))
                            Text(t("Draft with AI"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            androidx.compose.material3.Switch(draft && read, { on ->
                                setRules(rules.copy(noDraftApps = if (on) rules.noDraftApps - pkg else rules.noDraftApps + pkg))
                            }, enabled = read, modifier = Modifier.testTag("draft-$pkg"))
                        }
                    }
                }
            }
            if (rules.autoSend.isNotEmpty()) {
                Line()
                Text(t("Replies sent without asking"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
                rules.autoSend.sorted().forEach { k ->
                    SettingRow(HIcons.Send, k.substringAfter('|'), "", trailing = { TextButton(onClick = { setRules(rules.copy(autoSend = rules.autoSend - k)) }) { Text(t("Ask again")) } })
                }
            }
        }

        Section(t("Permissions")) {
            val notif = g.phone.notificationsOn()
            SettingRow(HIcons.Bell, t("Notifications"), if (notif) t("Reminders can alert you") else t("Off: reminders can't alert you. Tap to turn on."), if (notif) t("On") else t("Off"), onClick = if (notif) null else ({ onOpen(NoteAction.NOTIFICATION_SETTINGS) }))
            Line()
            SettingRow(HIcons.Clock, t("On-time alerts"), if (g.scheduler.exact()) t("Reminders arrive at the exact minute") else t("Your phone may deliver reminders a few minutes late"), if (g.scheduler.exact()) t("On") else t("Off"))
            Line()
            SettingRow(HIcons.Event, t("Calendar"), if (calendarAllowed) t("Hapuya adds events and reads the day you ask about") else t("Asked the first time you add or list an event"), if (calendarAllowed) t("Allowed") else t("Not yet"))
            Line()
            val batteryOk = g.phone.batteryOk()
            SettingRow(
                HIcons.Bolt, t("Battery saver"),
                if (batteryOk) t("Hapuya can run in the background, so reminders arrive on time") else t("Your phone may stop Hapuya in the background. Tap for the steps."),
                if (batteryOk) t("OK") else t("Set up"), tag = "battery", onClick = { battery = true },
            )
        }

        Section(t("Appearance")) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(HIcons.Palette, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Text(t("Theme"), style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(10.dp))
                Text(t("Colours"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    COLOUR_THEMES.filter { it.key != "wallpaper" || wallpaperColours }.forEach { pal ->
                        val on = g.prefs.palette == pal.key
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp).clickable { g.prefs.choosePalette(pal.key) }.testTag("palette-${pal.key}")) {
                            androidx.compose.foundation.layout.Box(
                                Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(if (pal.key == "wallpaper") MaterialTheme.colorScheme.primary else pal.swatch)
                                    .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.CircleShape) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) { if (on) Icon(androidx.compose.material.icons.Icons.Filled.Done, t("Selected"), tint = androidx.compose.ui.graphics.Color.White) }
                            Text(t(pal.label), style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(t("Light or dark"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val options = listOf("system" to t("System"), "light" to t("Light"), "dark" to t("Dark"))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, (key, label) ->
                        SegmentedButton(selected = g.prefs.theme == key, onClick = { g.prefs.chooseTheme(key) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label) }
                    }
                }
            }
        }

        Section(t("Language")) {
            val current = com.hapuya.android.core.I18n.LANGUAGES.firstOrNull { it.tag == g.prefs.language } ?: com.hapuya.android.core.I18n.LANGUAGES.first()
            SettingRow(
                HIcons.Chat, t("Language"),
                if (com.hapuya.android.core.I18n.english) "" else t("Commands in this language need the on-phone AI. English commands always work."),
                value = if (current.tag.isEmpty()) t(current.label) else current.label,
                tag = "language", onClick = { choosingLanguage = true },
            )
        }

        Section(t("Activity · last 90 days")) {
            if (receipts.isEmpty()) SettingRow(HIcons.History, t("Nothing yet"), t("Each thing Hapuya does for you is recorded here."))
            else OutlinedTextField(
                query, { query = it }, placeholder = { Text(t("Search activity")) }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("activity-search"),
            )
            val found = receipts.filter { r -> query.isBlank() || listOf(r.headline, r.detail, r.command).any { it.contains(query.trim(), ignoreCase = true) } }
            if (receipts.isNotEmpty() && found.isEmpty()) Text("No activity matches “$query”.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            (if (allActivity || query.isNotBlank()) found.take(100) else found.take(5)).forEachIndexed { i, r ->
                if (i > 0) Line()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(t(r.headline), style = MaterialTheme.typography.titleSmall,
                            color = when { r.headline.startsWith("Failed") -> MaterialTheme.colorScheme.error; r.headline.startsWith("Needs you") -> MaterialTheme.colorScheme.tertiary; else -> MaterialTheme.colorScheme.onSurface })
                        Text(r.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(Fmt.dateTime(r.time.toLocal(), now.toLocalDate()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (query.isBlank() && found.size > 5) TextButton(onClick = { allActivity = !allActivity }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(if (allActivity) t("Show less") else "Show all (${found.size})") }
        }

        Section(t("About")) {
            SettingRow(HIcons.Sparkle, "Hapuya", "Version ${BuildConfig.VERSION_NAME} · test build")
            Line()
            SettingRow(HIcons.Chat, t("Show the welcome again"), "", onClick = onReplayWelcome)
            val crash = remember { com.hapuya.android.Crashes.last(ctx) }
            if (crash != null) {
                Line()
                SettingRow(
                    HIcons.Bug, t("Hapuya closed unexpectedly"),
                    t("A report is saved on this phone. It holds only where in the code it happened, never your data. Tap to send it."),
                    tag = "crash", onClick = { com.hapuya.android.Crashes.share(ctx) },
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (battery) BatteryDialog(onOpen = { com.hapuya.android.exec.Battery.open(ctx); battery = false }, onDismiss = { battery = false })

    if (choosingLanguage) {
        AlertDialog(
            onDismissRequest = { choosingLanguage = false },
            title = { Text(t("Language")) },
            text = {
                Column {
                    com.hapuya.android.core.I18n.LANGUAGES.forEach { l ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                g.prefs.chooseLanguage(l.tag); com.hapuya.android.core.I18n.apply(l.tag); choosingLanguage = false
                            }.testTag("lang-${l.tag.ifEmpty { "phone" }}").padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(selected = g.prefs.language == l.tag, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(if (l.tag.isEmpty()) t(l.label) else l.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingLanguage = false }) { Text(t("Cancel")) } },
        )
    }

    renaming?.let { current ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(t("Name your assistant")) },
            text = {
                Column {
                    Text(t("It will answer to this name when you speak or type."), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(current, { renaming = it.take(20) }, singleLine = true, label = { Text(t("Name")) }, modifier = Modifier.testTag("rename-field"))
                }
            },
            confirmButton = { TextButton(onClick = { g.prefs.chooseName(current); renaming = null }, modifier = Modifier.testTag("rename-save")) { Text(t("Save")) } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(t("Cancel")) } },
        )
    }
    pickTime?.let { which ->
        val mins = if (which == "morning") rules.morning else rules.evening
        PickTime(LocalTime.of(mins / 60, mins % 60), if (which == "morning") t("Morning briefing") else t("Evening briefing"), onPicked = { t ->
            val v = t.hour * 60 + t.minute
            setRules(if (which == "morning") rules.copy(morning = v) else rules.copy(evening = v))
            pickTime = null
        }, onDismiss = { pickTime = null })
    }
    if (stored) AlertDialog(
        onDismissRequest = { stored = false },
        title = { Text(t("What Hapuya stores")) },
        text = {
            Text(
                "On this phone only, encrypted:\n\n" +
                    "• Your reminders: title, time and repeat.\n" +
                    "• Chat messages from notifications you allowed, for 7 days. Never codes, bank, payment, password or health alerts.\n" +
                    "• An activity record of what Hapuya did, for 90 days.\n" +
                    "• Your settings and, if you connect one, your AI's address. A key is kept encrypted.\n\n" +
                    "Calendar events live in your calendar, and alarms and timers in your Clock app.\n\n" +
                    "Hapuya has no account and no server. If you connect an online AI, only the words of a command are sent, never your messages.",
            )
        },
        confirmButton = { TextButton(onClick = { stored = false }) { Text(t("OK")) } },
    )
    if (wipe) AlertDialog(
        onDismissRequest = { wipe = false },
        title = { Text(t("Delete all your data?")) },
        text = { Text("This removes ${reminders.size} reminders, ${messages.size} messages and all activity records from this phone, and cancels their alerts. It can't be undone. Calendar events, alarms and timers are not touched.") },
        confirmButton = {
            TextButton(onClick = {
                reminders.forEach { g.scheduler.cancel(it.id) }
                g.store.clearAll()
                g.session.clear()
                runCatching { BriefingSchedule.scheduleAll(ctx, Rules()) }
                wipe = false
            }) { Text(t("Delete everything"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { wipe = false }) { Text(t("Keep my data")) } },
    )
}

/** PRD F2: the steps for this phone's brand, then the phone's own settings screen. */
@Composable
fun BatteryDialog(onOpen: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Keep reminders on time")) },
        text = {
            Column {
                Text(t("Some phones stop apps in the background to save battery. On this phone:"), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                com.hapuya.android.exec.Battery.steps().forEachIndexed { i, step ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(22.dp))
                        Text(t(step), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onOpen, modifier = Modifier.testTag("battery-open")) { Text(t("Open settings")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Not now")) } },
    )
}
