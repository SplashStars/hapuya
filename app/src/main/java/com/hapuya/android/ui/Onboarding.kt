package com.hapuya.android.ui

import com.hapuya.android.core.t
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** The Hapuya mark: the tick from the app icon. */
@Composable
fun Mark(size: Int = 96) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.28f).dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size((size * 0.6f).dp))
    }
}

@Composable
private fun Point(icon: ImageVector, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Three short pages: what Hapuya does, how the user stays in control, and the one
 * permission reminders need. [notificationsOn] reflects the live permission.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Onboarding(
    notificationsOn: Boolean, onAllowNotifications: () -> Unit, onDone: () -> Unit,
    name: String = "Hapuya", onName: (String) -> Unit = {},
) {
    val pages = 4
    val pager = rememberPagerState(pageCount = { pages })
    var typed by remember { mutableStateOf(if (name == "Hapuya") "" else name) }
    val scope = rememberCoroutineScope()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDone, modifier = Modifier.testTag("skip")) { Text(t("Skip")) }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = if (page == 0) Alignment.CenterHorizontally else Alignment.Start) {
                    when (page) {
                        0 -> {
                            Mark()
                            Spacer(Modifier.height(28.dp))
                            Text(t("Leave it to Hapuya"), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                t("Say or type what you need. Hapuya sets the reminder, adds the event, or starts the alarm or timer."),
                                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                            )
                        }
                        1 -> {
                            Text(t("What would you like to call me?"), style = MaterialTheme.typography.headlineMedium)
                            Spacer(Modifier.height(10.dp))
                            Text("Give me a name and I'll answer to it: “${typed.ifBlank { "Ada" }}, remind me at 5 to call Mum.”", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(20.dp))
                            OutlinedTextField(
                                typed, { typed = it.take(20); onName(typed) }, label = { Text(t("Assistant's name")) }, singleLine = true,
                                placeholder = { Text("Hapuya") },
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth().testTag("name"),
                            )
                            Spacer(Modifier.height(12.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Hapuya", "Ada", "Nova", "Zara", "Max", "Kemi").forEach { n ->
                                    FilterChip(selected = (typed.ifBlank { "Hapuya" }) == n, onClick = { typed = n; onName(n) }, label = { Text(n) })
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(t("You can change it any time in Settings."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        2 -> {
                            Text(t("You stay in control"), style = MaterialTheme.typography.headlineMedium)
                            Spacer(Modifier.height(16.dp))
                            Point(Icons.Filled.Check, t("You confirm first"), t("Hapuya shows what it understood. Nothing happens until you tap Confirm."))
                            Point(HIcons.Shield, t("Private and offline"), t("It works on this phone with no account. Your reminders never leave it."))
                            Point(HIcons.Block, t("Clear limits"), t("Hapuya never moves money, buys or books anything."))
                        }
                        else -> {
                            Text(t("Let reminders reach you"), style = MaterialTheme.typography.headlineMedium)
                            Spacer(Modifier.height(16.dp))
                            Point(HIcons.Bell, t("Notifications"), t("Hapuya alerts you at the right minute, with Done and Snooze buttons."))
                            Spacer(Modifier.height(8.dp))
                            if (notificationsOn) Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(t("Notifications are on"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            } else Button(onClick = onAllowNotifications, modifier = Modifier.testTag("allow-notifications")) { Text(t("Allow notifications")) }
                            Spacer(Modifier.height(20.dp))
                            Point(HIcons.Sparkle, t("AI is optional"), t("Hapuya understands everyday commands by itself. You can connect an AI later in the AI tab."))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), horizontalArrangement = Arrangement.Center) {
                repeat(pages) { i ->
                    val c by animateColorAsState(if (pager.currentPage == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "dot")
                    Box(Modifier.padding(4.dp).size(if (pager.currentPage == i) 10.dp else 8.dp).clip(CircleShape).background(c))
                }
            }
            Button(
                onClick = { if (pager.currentPage < pages - 1) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else onDone() },
                modifier = Modifier.fillMaxWidth().height(54.dp).testTag("next"),
            ) { Text(if (pager.currentPage < pages - 1) t("Next") else t("Get started"), style = MaterialTheme.typography.titleMedium, color = Color.Unspecified) }
        }
    }
}
