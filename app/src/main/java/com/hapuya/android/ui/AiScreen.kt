package com.hapuya.android.ui

import com.hapuya.android.core.t
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hapuya.android.ai.AiHub
import com.hapuya.android.ai.BuiltIn
import com.hapuya.android.ai.ModelState
import com.hapuya.android.ai.ModelStore
import com.hapuya.android.ai.OwnAi
import com.hapuya.android.ai.Step
import com.hapuya.android.ai.StepState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiScreen(ai: AiHub, brain: com.hapuya.android.core.Brain? = null, modifier: Modifier = Modifier) {
    val allowed by ai.allowed.collectAsState()
    val model by ai.model.collectAsState()
    val builtIn by ai.builtIn.collectAsState()
    val server by ai.server.collectAsState()
    val apps by ai.apps.collectAsState()
    val scope = rememberCoroutineScope()

    var consent by remember { mutableStateOf(false) }
    var steps by remember { mutableStateOf<List<Step>?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var mobileData by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }
    var confirmDeleteModel by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var using by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val quality by ai.quality.collectAsState()

    LaunchedEffect(Unit) { ai.refreshLocal(); ai.refreshBuiltIn() }
    LaunchedEffect(allowed, model, builtIn, server) { using = ai.available() }

    fun connect() {
        consent = false
        connecting = true
        steps = emptyList()
        scope.launch {
            runCatching { ai.connectAll { s -> steps = s } }
            connecting = false
            // PRD F13: check the AI that will be used, and badge it.
            val name = runCatching { ai.available() }.getOrNull()
            if (name != null && brain != null) {
                checking = true
                runCatching { brain.qualityCheck() }.onSuccess { ai.saveQuality(name, it.label) }
                checking = false
            }
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // --- status ---
        Card(colors = CardDefaults.cardColors(containerColor = if (allowed && using != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(HIcons.Sparkle)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            when { !allowed -> t("AI is off"); using != null -> t("AI is on"); else -> t("AI is allowed, none ready yet") },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        using?.takeIf { allowed }?.let { name ->
                            Text(t("Using: %s").replace("%s", name), style = MaterialTheme.typography.bodyMedium)
                            val q = quality[name]
                            if (checking) Text(t("Checking how well it understands…"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else if (q != null) Text(
                                t("Quality: %s").replace("%s", t(q)) + " · " + t(when (q) { "Full" -> "understands everyday commands well"; "Basic" -> "you'll always see a check before anything happens"; else -> "Hapuya keeps to its own rules" }),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (q == "Not usable") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("ai-quality"),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (!allowed) t("Hapuya already understands everyday commands by itself, offline. An AI helps with unusual wording. Tap once and Hapuya finds and sets up the AI you already have.")
                    else t("Hapuya's own rules answer first. An AI is asked only when the rules can't place a command, and its answer is always checked before you see it."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { if (allowed) connect() else consent = true }, enabled = !connecting, modifier = Modifier.testTag("connect")) {
                        Text(if (allowed) t("Check again") else t("Connect my AI"))
                    }
                    if (allowed) TextButton(onClick = { confirmOff = true }) { Text(t("Turn AI off")) }
                }
            }
        }

        // --- what Hapuya can use ---
        Text(t("What Hapuya can use"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
            Column {
                SourceRow(HIcons.Rules, t("Hapuya's own rules"), t("Always on · offline · instant"), ok = true)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val pct: (Long) -> Float = { (it.toFloat() / ModelStore.SIZE).coerceIn(0f, 1f) }
                when (val m = model) {
                    ModelState.Ready -> SourceRow(HIcons.Chip, t("Offline AI model"), t("Ready · works with no internet"), ok = true, action = t("Delete"), onAction = { confirmDeleteModel = true })
                    is ModelState.Downloading -> SourceRow(HIcons.Download, t("Offline AI model"), "Downloading · ${(pct(m.bytes) * 100).toInt()}% of 2.6 GB", progress = pct(m.bytes), action = t("Pause"), onAction = { ai.stopModelDownload() })
                    is ModelState.Checking -> SourceRow(HIcons.Shield, t("Offline AI model"), t("Checking the file is genuine…"), progress = pct(m.bytes))
                    is ModelState.Paused -> SourceRow(HIcons.Download, t("Offline AI model"), "Paused at ${(pct(m.bytes) * 100).toInt()}% of 2.6 GB", action = if (allowed) t("Resume") else null, onAction = { if (ai.onWifi()) ai.startModelDownload() else mobileData = true })
                    is ModelState.Failed -> SourceRow(HIcons.Download, t("Offline AI model"), m.message, action = if (allowed) t("Try again") else null, onAction = { if (ai.onWifi()) ai.startModelDownload() else mobileData = true })
                    ModelState.Missing -> SourceRow(HIcons.Download, t("Offline AI model"), t("Not downloaded · 2.6 GB, then works offline"), action = if (allowed) t("Download") else null, onAction = { if (ai.onWifi()) ai.startModelDownload() else mobileData = true })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SourceRow(
                    HIcons.Phone, t("Phone's built-in AI"),
                    when (builtIn) {
                        BuiltIn.READY -> t("Ready · works offline")
                        BuiltIn.DOWNLOADABLE -> t("This phone supports it · set up when you connect")
                        BuiltIn.DOWNLOADING -> t("The phone is downloading it")
                        BuiltIn.NONE -> t("Not on this phone")
                        BuiltIn.UNKNOWN -> t("Checking…")
                    },
                    ok = builtIn == BuiltIn.READY,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val s = server
                if (s != null) SourceRow(
                    HIcons.Link, if (OwnAi.isOnPhone(s.baseUrl)) t("AI running on this phone") else t("Your own AI"),
                    "${s.model} · ${OwnAi.host(s.baseUrl)}" + if (OwnAi.isOnPhone(s.baseUrl)) " · offline" else "", ok = true, action = t("Forget"), onAction = { ai.forgetServer() },
                ) else SourceRow(HIcons.Link, t("AI running on this phone"), if (allowed) t("None found") else t("Looked for when you connect"))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                SourceRow(
                    HIcons.Apps, t("AI apps"),
                    if (apps.isNotEmpty()) "${apps.joinToString { it.name }} · Hapuya hands over a command when you ask" else if (allowed) t("None installed (ChatGPT, Gemini, Claude…)") else t("Linked when you connect"),
                    ok = apps.isNotEmpty(),
                )
            }
        }

        // --- privacy ---
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp)) {
                Icon(HIcons.Shield, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(
                    t("An AI only ever sees the words of the command you typed. It can't act: Hapuya checks every answer, blocks payments and purchases itself, and you confirm before anything happens."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) t("Hide advanced") else t("Advanced: I have my own AI address or key")) }
        AnimatedVisibility(advanced) { Advanced(ai) }
        Spacer(Modifier.height(24.dp))
    }

    // --- one approval ---
    if (consent) ModalBottomSheet(onDismissRequest = { consent = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t("Connect your AI?"), style = MaterialTheme.typography.headlineSmall)
            Text(t("After you allow, Hapuya does this by itself:"), style = MaterialTheme.typography.bodyLarge)
            listOf(
                HIcons.Phone to t("Turns on your phone's built-in AI, if it has one"),
                HIcons.Link to t("Finds an AI app already running on this phone and uses it"),
                HIcons.Apps to t("Links AI apps like ChatGPT or Gemini, to hand a command over when you ask"),
                HIcons.Download to t("Downloads an offline AI model (2.6 GB, on Wi-Fi) if nothing else works offline"),
            ).forEach { (icon, text) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                t("Only the words of a command are used. No messages, contacts, passwords or banking details. You can turn this off at any time."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { connect() }, modifier = Modifier.fillMaxWidth().testTag("allow")) { Text(t("Allow and connect")) }
            TextButton(onClick = { consent = false }, modifier = Modifier.fillMaxWidth()) { Text(t("Not now")) }
        }
    }

    // --- progress ---
    steps?.let { list ->
        ModalBottomSheet(onDismissRequest = { if (!connecting) steps = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (connecting) t("Setting up…") else t("All set"), style = MaterialTheme.typography.headlineSmall)
                list.forEach { st ->
                    Row(verticalAlignment = Alignment.Top) {
                        when (st.state) {
                            StepState.RUNNING -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            StepState.OK -> Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                            StepState.PENDING -> Icon(HIcons.Clock, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(22.dp))
                            else -> Icon(HIcons.Block, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(st.title, style = MaterialTheme.typography.titleSmall)
                            if (st.detail.isNotBlank()) Text(st.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (!connecting) {
                    Text(
                        if (using != null) "Hapuya will now use $using when its own rules need help." else t("No AI is ready yet. Hapuya keeps working with its own rules in the meantime."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = { steps = null }, modifier = Modifier.fillMaxWidth().testTag("connect-done")) { Text(t("Done")) }
                }
            }
        }
    }

    if (mobileData) AlertDialog(
        onDismissRequest = { mobileData = false },
        title = { Text(t("Download without Wi-Fi?")) },
        text = { Text(t("The offline AI model is 2.6 GB. You're not on Wi-Fi, so this may use your mobile data.")) },
        confirmButton = { TextButton(onClick = { mobileData = false; ai.startModelDownload() }) { Text(t("Download anyway")) } },
        dismissButton = { TextButton(onClick = { mobileData = false }) { Text(t("Wait for Wi-Fi")) } },
    )
    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        title = { Text(t("Turn AI off?")) },
        text = { Text(t("Hapuya forgets every AI connection and any saved key, and goes back to its own rules. A downloaded offline model stays on the phone until you delete it.")) },
        confirmButton = { TextButton(onClick = { confirmOff = false; scope.launch { ai.disconnectAll() } }) { Text(t("Turn off")) } },
        dismissButton = { TextButton(onClick = { confirmOff = false }) { Text(t("Keep it on")) } },
    )
    if (confirmDeleteModel) AlertDialog(
        onDismissRequest = { confirmDeleteModel = false },
        title = { Text(t("Delete the offline AI model?")) },
        text = { Text(t("This frees 2.6 GB. You can download it again later.")) },
        confirmButton = { TextButton(onClick = { confirmDeleteModel = false; scope.launch { ai.deleteModel() } }) { Text(t("Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDeleteModel = false }) { Text(t("Keep it")) } },
    )
}

@Composable
private fun SourceRow(icon: ImageVector, title: String, status: String, ok: Boolean = false, progress: Float? = null, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ok) IconBadge(icon) else IconBadge(icon, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceContainerHighest)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        if (action != null) { Spacer(Modifier.width(8.dp)); FilledTonalButton(onClick = onAction) { Text(action) } }
    }
}

@Composable
private fun Advanced(ai: AiHub) {
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(t("For people who already have an AI address: a PC running Ollama or LM Studio on the same Wi-Fi, or your own OpenAI, Gemini or Claude key."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "OpenAI" to "https://api.openai.com/v1", "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
                    "Claude" to "https://api.anthropic.com/v1", "PC: Ollama" to "http://192.168.1.10:11434/v1", "PC: LM Studio" to "http://192.168.1.10:1234/v1",
                ).forEach { (n, u) -> AssistChip(onClick = { url = u }, label = { Text(n) }) }
            }
            OutlinedTextField(url, { url = it }, label = { Text(t("Address")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                key, { key = it }, label = { Text(t("Key (leave empty for a PC)")) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(modelName, { modelName = it }, label = { Text(t("Model (Find fills this in)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy && url.isNotBlank(), onClick = {
                    busy = true; status = t("Looking…")
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { OwnAi.models(url.trim(), key.ifBlank { null }) } }
                        r.onSuccess { modelName = it.firstOrNull().orEmpty(); status = if (it.isEmpty()) t("Reached it, but it listed no models.") else "Found ${it.size}: ${it.take(5).joinToString()}" }
                            .onFailure { status = "Couldn't reach it: ${it.message}" }
                        busy = false
                    }
                }) { Text(t("Find models")) }
                Button(enabled = !busy && url.isNotBlank() && modelName.isNotBlank(), onClick = { ask = true }) { Text(t("Save")) }
            }
            if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(t("Use this AI?")) },
        text = {
            Text(
                if (OwnAi.isOnPhone(url)) t("Your commands go to the AI app on this phone. Nothing leaves the phone.")
                else "The words of commands Hapuya's rules can't place go to ${OwnAi.host(url)}" + (if (key.isNotBlank()) " under your own account" else "") +
                    ". Nothing else is sent. Your key is stored encrypted on this phone only.",
            )
        },
        confirmButton = { TextButton(onClick = { ai.saveServer(url, modelName, key); key = ""; ask = false; status = t("Saved.") }) { Text(t("Allow")) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(t("Cancel")) } },
    )
}
