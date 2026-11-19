package com.hapuya.android

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hapuya.android.ai.AiHub
import com.hapuya.android.core.Brain
import com.hapuya.android.data.Box
import com.hapuya.android.data.KeystoreBox
import com.hapuya.android.data.Store
import com.hapuya.android.exec.AndroidPhone
import com.hapuya.android.exec.Phone
import com.hapuya.android.exec.Scheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDateTime

/** Small settings kept in plain preferences (nothing personal). */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("hapuya", Context.MODE_PRIVATE)
    var onboarded by mutableStateOf(p.getBoolean("onboarded", false))
        private set
    /** "system", "light" or "dark". */
    var theme by mutableStateOf(p.getString("theme", "system") ?: "system")
        private set

    /** Colour theme: green, ocean, sunset, berry, graphite or wallpaper. */
    var palette by mutableStateOf(p.getString("palette", "green") ?: "green")
        private set
    /** The name the user gave their assistant (it answers to it). */
    var name by mutableStateOf(p.getString("name", "Hapuya") ?: "Hapuya")
        private set
    /** "" = the phone's language; otherwise a language tag such as "es". */
    var language by mutableStateOf(p.getString("language", "") ?: "")
        private set

    /** The battery steps were shown once on Home (Settings keeps them). */
    var batteryTipDone by mutableStateOf(p.getBoolean("batteryTipDone", false))
        private set
    fun setBatteryTipDone() { batteryTipDone = true; p.edit().putBoolean("batteryTipDone", true).apply() }
    fun setOnboarded() { onboarded = true; p.edit().putBoolean("onboarded", true).apply() }
    fun chooseTheme(t: String) { theme = t; p.edit().putString("theme", t).apply() }
    fun choosePalette(k: String) { palette = k; p.edit().putString("palette", k).apply() }
    fun chooseName(n: String) {
        name = n.trim().replace(Regex("""\s+"""), " ").take(20).ifBlank { "Hapuya" }
        p.edit().putString("name", name).apply()
    }
    fun chooseLanguage(tag: String) { language = tag; p.edit().putString("language", tag).apply() }
    fun reset() { p.edit().clear().apply(); onboarded = false; theme = "system"; palette = "green"; name = "Hapuya"; language = ""; batteryTipDone = false; com.hapuya.android.core.I18n.apply("") }
}

/** The app's parts, built once and shared by the screens, the alarm receiver and the download service. */
class Graph(
    val store: Store,
    val phone: Phone,
    val scheduler: Scheduler,
    val ai: AiHub,
    val brain: Brain,
    val prefs: Prefs,
    val billing: com.hapuya.android.money.Billing = com.hapuya.android.money.NoBilling(),
    val ads: com.hapuya.android.money.Ads = com.hapuya.android.money.NoAds(),
    /** End of the 3-month free period with no ads (epoch ms); 0 = over. */
    var freeUntil: Long = 0,
) {
    /** True while the user sees no ads: in the free period, or on the ad-free plan. */
    fun noAds(now: Long = System.currentTimeMillis()) = billing.adFree.value || now < freeUntil

    init { com.hapuya.android.core.I18n.apply(prefs.language) }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val session = Session(this, scope)

    companion object {
        @Volatile private var instance: Graph? = null

        fun get(ctx: Context): Graph = instance ?: synchronized(this) {
            instance ?: build(ctx.applicationContext, KeystoreBox(), null, null).also { instance = it }
        }

        /** Tests swap in a plain store, a fake phone and a fixed clock. */
        fun build(app: Context, box: Box, phone: Phone?, clock: (() -> LocalDateTime)?): Graph {
            val millis: () -> Long = if (clock != null) ({ clock().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }) else ({ System.currentTimeMillis() })
            val store = Store(File(app.filesDir, "hapuya.store"), box, millis)
            val ai = AiHub(app)
            val brain = if (clock != null) Brain(ai, clock) else Brain(ai)
            val prefs = Prefs(app)
            // Tests (a fake phone) get no Play Billing and no ad SDK.
            if (phone != null) return Graph(store, phone, Scheduler(app, store), ai, brain, prefs)
            val billing = com.hapuya.android.money.PlayBilling(app)
            val freeUntil = com.hapuya.android.money.FreePeriod.endsAt(app)
            val ads = com.hapuya.android.money.GoogleAds(BuildConfig.ADS_NATIVE_UNIT) { billing.adFree.value || System.currentTimeMillis() < freeUntil }
            return Graph(store, AndroidPhone(app), Scheduler(app, store), ai, brain, prefs, billing, ads, freeUntil)
        }

        fun replaceForTest(g: Graph?) { instance = g }
    }
}

class HapuyaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Crashes.install(this)
        // Started before the first unlock (a reminder alarm after a restart): the main store
        // can't be opened yet, so leave it alone. LockedBoot handles that case.
        if (!com.hapuya.android.exec.LockedBoot.unlocked(this)) return
        val g = Graph.get(this)
        // Alarms can be dropped while the app was force-stopped or updated; make sure they are all set.
        g.scope.launch(Dispatchers.Default) {
            runCatching { g.scheduler.rescheduleAll() }
            runCatching { com.hapuya.android.exec.BriefingSchedule.scheduleAll(this@HapuyaApp, g.store.rules.value) }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The offline AI holds about 2 GB; let it go once Hapuya is in the background and memory is tight.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            val g = Graph.get(this)
            g.scope.launch(Dispatchers.Default) { g.ai.unload() }
        }
    }
}
