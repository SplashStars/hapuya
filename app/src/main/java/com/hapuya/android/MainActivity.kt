package com.hapuya.android

import com.hapuya.android.core.t
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.lifecycle.lifecycleScope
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
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material.icons.filled.Menu
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
import com.hapuya.android.ui.InboxScreen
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
    /** PRD F10: export every piece of user data to a file the user picks. */
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri)?.use { it.write(g.store.exportJson().toByteArray()) } }
            .onSuccess { g.store.log("Data exported", t("Everything Hapuya holds, saved as a file you chose"), "", "You") }
    }
    private var pickResult: ((Pair<String, String>?) -> Unit)? = null
    private var pickEmail = false
    /** The Contact Picker: Android grants access to the one contact chosen, so no contacts permission is needed. */
    private val pickContact = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = pickResult; pickResult = null
        val uri = r.data?.data
        val got = uri?.let {
            runCatching {
                val col = if (pickEmail) android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS else android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER
                contentResolver.query(it, arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME, col), null, null, null)?.use { c ->
                    if (c.moveToFirst()) (c.getString(0).orEmpty() to c.getString(1).orEmpty()) else null
                }
            }.getOrNull()
        }
        cb?.invoke(got)
    }
    private var permResult: ((Boolean) -> Unit)? = null
    private val askOne = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> permResult?.invoke(ok); permResult = null; resumed++ }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }
    private val listen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { tab = "home"; g.session.submit(it) }
    }

    private val voiceIntent get() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PROMPT, "What should ${g.prefs.name} do?")
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .apply { if (g.prefs.language.isNotEmpty()) putExtra(RecognizerIntent.EXTRA_LANGUAGE, com.hapuya.android.core.I18n.locale.toLanguageTag()) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        g = Graph.get(this)
        g.session.requestCalendar = { cb ->
            calendarResult = cb
            askCalendar.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        }
        g.session.navigate = ::go
        g.session.pickContact = { email, cb ->
            pickResult = cb; pickEmail = email
            val type = if (email) android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_TYPE else android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE
            runCatching { pickContact.launch(Intent(Intent.ACTION_PICK).setType(type)) }.onFailure { pickResult = null; cb(null) }
        }
        g.session.requestPermission = { perm, cb -> permResult = cb; runCatching { askOne.launch(perm) }.onFailure { permResult = null; cb(false) } }
        // The ad-free plan takes effect at once: drop any ad on screen.
        lifecycleScope.launch { g.billing.adFree.collect { if (it) g.ads.stop() } }
        val voice = packageManager.resolveActivity(voiceIntent, 0) != null
        handle(intent)
        setContent {
            HapuyaTheme(g.prefs.theme, g.prefs.palette) {
                @Suppress("UNUSED_VARIABLE") val tick = resumed
                if (!g.prefs.onboarded || replayWelcome) {
                    Onboarding(
                        name = g.prefs.name, onName = g.prefs::chooseName,
                        notificationsOn = g.phone.notificationsOn(),
                        onAllowNotifications = ::allowNotifications,
                        onDone = { g.prefs.setOnboarded(); replayWelcome = false; g.ads.start(this@MainActivity) },
                    )
                } else Root(
                    g, tab, { tab = it }, voice, onMic = { runCatching { listen.launch(voiceIntent) } }, ::go,
                    calendarAllowed = g.phone.hasCalendarAccess(), onReplay = { replayWelcome = true },
                    onExport = { runCatching { export.launch("hapuya-data-${java.time.LocalDate.now()}.json") } },
                )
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
        // Ad-free plan: ask Play what the user holds (restore, lapse). Ads start after the welcome.
        g.billing.refresh()
        if (g.prefs.onboarded) g.ads.start(this)
        // AI sets itself up (on-phone only), then checks how well it understands before it's trusted.
        if (g.prefs.onboarded) lifecycleScope.launch {
            runCatching {
                g.ai.autoSetup()
                val name = g.ai.available()
                if (name != null && g.ai.quality.value[name] == null) g.ai.saveQuality(name, g.brain.qualityCheck().label)
            }
        }
        // Proactive help: the next meeting's heads-up and the hourly follow-up check.
        runCatching { com.hapuya.android.exec.MeetingAlerts.schedule(this, g); com.hapuya.android.exec.FollowUps.schedule(this) }
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(EXTRA_TAB)?.let { tab = it }
        // Opened as the phone's assistant (hold the home or side button): start listening at once.
        if (intent.action == Intent.ACTION_ASSIST || intent.action == Intent.ACTION_VOICE_COMMAND) {
            intent.action = Intent.ACTION_MAIN
            tab = "home"
            if (g.prefs.onboarded) window.decorView.post { runCatching { listen.launch(voiceIntent) } }
        }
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
            NoteAction.NOTIFICATION_ACCESS -> runCatching { startActivity(com.hapuya.android.inbox.InboxService.accessSettings()) }
            NoteAction.OPEN_INBOX -> tab = "inbox"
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

/** Where the side menu can take you. */
private data class Place(val key: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val PLACES = listOf(
    Place("home", "Home", Icons.Filled.Home),
    Place("inbox", "Inbox", HIcons.Chat),
    Place("upcoming", "Upcoming", HIcons.Bell),
    Place("ai", "AI", HIcons.Sparkle),
    Place("more", "Settings", Icons.Filled.Settings),
)

/**
 * The app frame. Menus stay out of the way: swipe in from the left edge (or tap the
 * menu button) to move between Home, Inbox, Upcoming, AI and Settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Root(
    g: Graph, tab: String, onTab: (String) -> Unit, voice: Boolean, onMic: () -> Unit, onOpen: (Any) -> Unit,
    calendarAllowed: Boolean, onReplay: () -> Unit, onExport: () -> Unit = {},
) {
    val reminders by g.store.reminders.collectAsState()
    val nowMs = g.brain.now().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val overdue = reminders.count { !it.done && it.rrule.isBlank() && it.at < nowMs }
    val messages by g.store.messages.collectAsState()
    val unreadChats = messages.filter { !it.read }.map { it.pkg to it.conversation }.distinct().size
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    fun goTo(k: String) { onTab(k); scope.launch { drawer.close() } }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = !drawer.isOpen && tab != "home") { onTab("home") }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = true,
        drawerContent = {
            ModalDrawerSheet(Modifier.width(300.dp)) {
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 16.dp)) {
                    Mark(48)
                    Spacer(Modifier.height(14.dp))
                    Text(g.prefs.name, style = MaterialTheme.typography.headlineSmall)
                    Text(t("Your assistant"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                PLACES.forEach { p ->
                    val badge = when (p.key) { "inbox" -> unreadChats; "upcoming" -> overdue; else -> 0 }
                    NavigationDrawerItem(
                        label = { Text(t(p.label), style = MaterialTheme.typography.titleSmall) },
                        icon = { Icon(p.icon, null) },
                        badge = {
                            if (badge > 0) Badge(
                                containerColor = if (p.key == "upcoming") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            ) { Text("$badge") }
                        },
                        selected = tab == p.key,
                        onClick = { goTo(p.key) },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp).testTag("tab-${p.key}"),
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    t("Tip: swipe in from the left edge to open this menu."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }, modifier = Modifier.testTag("menu")) {
                            BadgedBox(badge = { if (overdue + unreadChats > 0 && tab == "home") Badge(Modifier.size(8.dp)) }) { Icon(Icons.Filled.Menu, t("Menu")) }
                        }
                    },
                    title = {
                        if (tab == "home") Row(verticalAlignment = Alignment.CenterVertically) {
                            Mark(30); Spacer(Modifier.width(10.dp)); Text(g.prefs.name, style = MaterialTheme.typography.titleLarge)
                        }
                        else Text(PLACES.firstOrNull { it.key == tab }?.label?.let { t(it) } ?: "", style = MaterialTheme.typography.headlineSmall)
                    },
                    actions = {
                        if (tab == "home" && g.session.feed.isNotEmpty()) IconButton(onClick = { g.session.clear() }, modifier = Modifier.testTag("new-chat")) {
                            Icon(Icons.Filled.Refresh, t("Start over"))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { inner ->
            Box(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner).imePadding()) {
                when (tab) {
                    "upcoming" -> UpcomingScreen(g, onNew = { onTab("home") })
                    "inbox" -> InboxScreen(
                        g, access = g.phone.hasNotificationAccess(), onAllowAccess = { onOpen(NoteAction.NOTIFICATION_ACCESS) },
                        onRemind = { onTab("home"); g.session.submit(it) },
                    )
                    "ai" -> AiScreen(g.ai, g.brain)
                    "more" -> MoreScreen(g, calendarAllowed, onOpen, onReplay, onExport)
                    else -> HomeScreen(g, voice, onMic, onOpen)
                }
            }
        }
    }
}
