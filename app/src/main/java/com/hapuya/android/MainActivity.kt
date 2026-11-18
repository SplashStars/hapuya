package com.hapuya.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hapuya.android.ai.OwnAi
import com.hapuya.android.exec.appSettingsIntent
import com.hapuya.android.ui.AiScreen
import com.hapuya.android.ui.HIcons
import com.hapuya.android.ui.HapuyaTheme
import com.hapuya.android.ui.HomeScreen
import com.hapuya.android.ui.Mark
import com.hapuya.android.ui.MoreScreen
import com.hapuya.android.ui.Onboarding
import com.hapuya.android.ui.UpcomingScreen

class MainActivity : ComponentActivity() {
    private lateinit var g: Graph
    private var tab by mutableStateOf("home")
    /** Bumped when the app comes back to the front, so permission lines refresh. */
    private var resumed by mutableIntStateOf(0)
    private var replayWelcome by mutableStateOf(false)
    private var calendarResult: ((Boolean) -> Unit)? = null

    private val askCalendar = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        calendarResult?.invoke(r.values.isNotEmpty() && r.values.all { it })
        calendarResult = null
        resumed++
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }
    private val listen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { tab = "home"; g.session.submit(it) }
    }

    private val voiceIntent get() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PROMPT, "What should Hapuya do?")
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        g = Graph.get(this)
        g.session.requestCalendar = { cb ->
            calendarResult = cb
            askCalendar.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        }
        g.session.navigate = ::go
        val voice = packageManager.resolveActivity(voiceIntent, 0) != null
        handle(intent)
        setContent {
            HapuyaTheme(g.prefs.theme) {
                @Suppress("UNUSED_VARIABLE") val tick = resumed
                if (!g.prefs.onboarded || replayWelcome) {
                    Onboarding(
                        notificationsOn = g.phone.notificationsOn(),
                        onAllowNotifications = ::allowNotifications,
                        onDone = { g.prefs.setOnboarded(); replayWelcome = false },
                    )
                } else Root(g, tab, { tab = it }, voice, onMic = { runCatching { listen.launch(voiceIntent) } }, ::go, calendarAllowed = g.phone.hasCalendarAccess(), onReplay = { replayWelcome = true })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        resumed++
        g.ai.refreshLocal()
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(EXTRA_TAB)?.let { tab = it }
        // An AI app's answer shared back to Hapuya: plain data for the open question, never a command.
        if (intent.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { tab = "home"; g.session.sharedBack(it) }
            intent.action = Intent.ACTION_MAIN
        }
    }

    private fun allowNotifications() {
        val canAsk = Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) || !asked)
        if (canAsk) { asked = true; askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        else runCatching { startActivity(appSettingsIntent(this)) }
    }

    /** Carries out a button that needs the phone: open Clock, open an event, switch tab, hand a command to an AI app. */
    private fun go(target: Any) {
        when (target) {
            is Open.Alarms -> g.phone.openClock(false)
            is Open.Timers -> g.phone.openClock(true)
            is Open.Event -> g.phone.openEvent(target.id)
            is Open.Upcoming, NoteAction.OPEN_UPCOMING -> tab = "upcoming"
            NoteAction.OPEN_CLOCK -> g.phone.openClock(false)
            NoteAction.CONNECT_AI -> tab = "ai"
            NoteAction.NOTIFICATION_SETTINGS -> allowNotifications()
            NoteAction.ASK_AI_APP -> {
                val cmd = g.session.waitingForApp ?: return
                val app = g.ai.apps.value.firstOrNull() ?: return g.session.cancelWaiting()
                runCatching { startActivity(OwnAi.handOff(app.pkg, g.brain.appPrompt(cmd))) }.onFailure { g.session.cancelWaiting() }
            }
        }
    }

    companion object {
        const val EXTRA_TAB = "tab"
        private var asked = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Root(g: Graph, tab: String, onTab: (String) -> Unit, voice: Boolean, onMic: () -> Unit, onOpen: (Any) -> Unit, calendarAllowed: Boolean, onReplay: () -> Unit) {
    val reminders by g.store.reminders.collectAsState()
    val nowMs = g.brain.now().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val overdue = reminders.count { !it.done && it.rrule.isBlank() && it.at < nowMs }
    BackHandler(enabled = tab != "home") { onTab("home") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (tab == "home") Row(verticalAlignment = Alignment.CenterVertically) { Mark(30); Spacer(Modifier.width(10.dp)); Text("Hapuya", style = MaterialTheme.typography.titleLarge) }
                    else Text(when (tab) { "upcoming" -> "Upcoming"; "ai" -> "AI"; else -> "More" }, style = MaterialTheme.typography.headlineSmall)
                },
                actions = {
                    if (tab == "home" && g.session.feed.isNotEmpty()) IconButton(onClick = { g.session.clear() }, modifier = Modifier.testTag("new-chat")) { Icon(Icons.Filled.Refresh, "Start over") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == "home", { onTab("home") }, { Icon(Icons.Filled.Home, null) }, label = { Text("Home") }, modifier = Modifier.testTag("tab-home"))
                NavigationBarItem(
                    tab == "upcoming", { onTab("upcoming") },
                    { BadgedBox(badge = { if (overdue > 0) Badge { Text("$overdue") } }) { Icon(HIcons.Bell, null) } },
                    label = { Text("Upcoming") }, modifier = Modifier.testTag("tab-upcoming"),
                )
                NavigationBarItem(tab == "ai", { onTab("ai") }, { Icon(HIcons.Sparkle, null) }, label = { Text("AI") }, modifier = Modifier.testTag("tab-ai"))
                NavigationBarItem(tab == "more", { onTab("more") }, { Icon(Icons.Filled.Settings, null) }, label = { Text("More") }, modifier = Modifier.testTag("tab-more"))
            }
        },
    ) { inner ->
        // The bottom bar already covers the navigation inset; only add what the keyboard needs beyond it.
        Box(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner).imePadding()) {
            when (tab) {
                "upcoming" -> UpcomingScreen(g, onNew = { onTab("home") })
                "ai" -> AiScreen(g.ai)
                "more" -> MoreScreen(g, calendarAllowed, onOpen, onReplay)
                else -> HomeScreen(g, voice, onMic, onOpen)
            }
        }
    }
}
