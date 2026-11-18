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

    fun setOnboarded() { onboarded = true; p.edit().putBoolean("onboarded", true).apply() }
    fun chooseTheme(t: String) { theme = t; p.edit().putString("theme", t).apply() }
    fun reset() { p.edit().clear().apply(); onboarded = false; theme = "system" }
}

/** The app's parts, built once and shared by the screens, the alarm receiver and the download service. */
class Graph(
    val store: Store,
    val phone: Phone,
    val scheduler: Scheduler,
    val ai: AiHub,
    val brain: Brain,
    val prefs: Prefs,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val session = Session(this, scope)

    companion object {
        @Volatile private var instance: Graph? = null

        fun get(ctx: Context): Graph = instance ?: synchronized(this) {
            instance ?: build(ctx.applicationContext, KeystoreBox(), null, null).also { instance = it }
        }

        /** Tests swap in a plain store, a fake phone and a fixed clock. */
        fun build(app: Context, box: Box, phone: Phone?, clock: (() -> LocalDateTime)?): Graph {
            val store = Store(File(app.filesDir, "hapuya.store"), box)
            val ai = AiHub(app)
            val brain = if (clock != null) Brain(ai, clock) else Brain(ai)
            return Graph(store, phone ?: AndroidPhone(app), Scheduler(app, store), ai, brain, Prefs(app))
        }

        fun replaceForTest(g: Graph?) { instance = g }
    }
}

class HapuyaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val g = Graph.get(this)
        // Alarms can be dropped while the app was force-stopped or updated; make sure they are all set.
        g.scope.launch(Dispatchers.Default) { runCatching { g.scheduler.rescheduleAll() } }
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
