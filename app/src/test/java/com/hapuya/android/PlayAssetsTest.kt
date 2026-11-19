package com.hapuya.android

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.hapuya.android.data.Box as StoreBox
import com.hapuya.android.data.Message
import com.hapuya.android.data.Reminder
import com.hapuya.android.exec.toMillis
import com.hapuya.android.ui.HapuyaTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime

private val GREEN = Color(0xFF0B6B5D)
private val GREEN_DARK = Color(0xFF064C42)
private val SPARK = Color(0xFFFFB95F)

/** The Hapuya mark (same paths as ic_launcher_foreground.xml), drawn at any size. */
@Composable
private fun Mark(sizeDp: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.size(sizeDp.dp)) {
        val k = size.width / 108f
        // The launcher foreground uses the middle 72 of 108 units; zoom so the tick fills the tile.
        val z = 1.25f
        fun p(x: Float, y: Float) = Offset((54 + (x - 54) * z) * k, (54 + (y - 54) * z) * k)
        val tick = Path().apply { moveTo(p(35f, 56f).x, p(35f, 56f).y); lineTo(p(48f, 69f).x, p(48f, 69f).y); lineTo(p(74f, 41f).x, p(74f, 41f).y) }
        drawPath(tick, Color.White, style = Stroke(width = 9f * k * z, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val c = listOf(74f to 60f, 76.2f to 65.3f, 81.5f to 67.5f, 76.2f to 69.7f, 74f to 75f, 71.8f to 69.7f, 66.5f to 67.5f, 71.8f to 65.3f)
        val spark = Path().apply { c.forEachIndexed { i, (x, y) -> val o = p(x, y); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }; close() }
        drawPath(spark, SPARK)
    }
}

/** Play Store graphics at exact pixel sizes (mdpi: 1 dp = 1 px). Output: app/build/play/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w700dp-h700dp-xxhdpi")
class PlayGraphicsTest {
    @get:Rule val rule = createComposeRule()

    /** 1 dp = 1 px inside, on a screen wide enough (2100 px) for the 1024 px graphic. */
    private fun px(content: @Composable () -> Unit) = rule.setContent {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, 1f)) { content() }
    }

    @Test
    fun appIcon512() {
        // Play rounds the corners itself: the icon is a full square, no transparency.
        px {
            Box(Modifier.size(512.dp).background(Brush.linearGradient(listOf(GREEN, GREEN_DARK))).testTag("icon"), contentAlignment = Alignment.Center) {
                Mark(512)
            }
        }
        rule.onNodeWithTag("icon").captureRoboImage("build/play/icon-512.png")
    }

}

/** The feature graphic is captured as a whole 1024 x 500 screen (mdpi: 1 dp = 1 px). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1024dp-h500dp-mdpi")
class PlayFeatureGraphicTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun featureGraphic1024x500() {
        rule.setContent {
            Row(
                Modifier.size(1024.dp, 500.dp).background(Brush.linearGradient(listOf(GREEN, GREEN_DARK), Offset.Zero, Offset(1024f, 500f))).padding(horizontal = 72.dp).testTag("feature"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(220.dp).clip(RoundedCornerShape(52.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { Mark(220) }
                Spacer(Modifier.width(56.dp))
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    androidx.compose.material3.Text("Hapuya", color = Color.White, fontSize = 84.sp, fontWeight = FontWeight.Bold)
                    androidx.compose.material3.Text("Leave it to us.", color = SPARK, fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
                    androidx.compose.material3.Text("Reminders, calendar and chats by voice.\nPrivate, on your phone.", color = Color.White.copy(alpha = 0.9f), fontSize = 30.sp, lineHeight = 40.sp)
                }
            }
        }
        captureScreenRoboImage("build/play/feature-1024x500.png")
    }
}

/** Phone screenshots for the listing, 1079 x 2160 (within Play's 2:1 limit). Output: app/build/play/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h823dp-420dpi")
class PlayScreenshotsTest {
    @get:Rule val rule = createComposeRule()
    private val now = LocalDateTime.of(2026, 10, 26, 8, 30) // Monday morning
    private lateinit var g: Graph
    private lateinit var phone: FakePhone
    private var tab by mutableStateOf("home")
    private var theme by mutableStateOf("light")

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "hapuya.store").delete()
        phone = FakePhone()
        g = Graph.build(app, StoreBox.Plain, phone, clock = { now })
        Graph.replaceForTest(g)
    }

    @After
    fun tearDown() {
        com.hapuya.android.core.I18n.apply("")
        Graph.replaceForTest(null)
    }

    private fun show() = rule.setContent {
        HapuyaTheme(theme, g.prefs.palette) { Root(g, tab, { tab = it }, voice = true, onMic = {}, onOpen = {}, calendarAllowed = true, onReplay = {}) }
    }

    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/play/$name.png") }

    private fun say(text: String) {
        rule.onNodeWithTag("input").performTextInput(text)
        rule.onNodeWithTag("send").performClick()
        rule.waitUntil(5_000) { shadowOf(android.os.Looper.getMainLooper()).idle(); !g.session.busy && g.session.feed.lastOrNull() !is UserSaid }
        rule.waitForIdle()
    }

    private fun seed() {
        fun r(id: Long, title: String, at: LocalDateTime, rrule: String = "") = g.store.put(Reminder(id = id, title = title, at = at.toMillis(), rrule = rrule))
        r(1, "Call Mum", now.withHour(18).withMinute(0))
        r(2, "Pay the electricity bill", now.plusDays(1).withHour(9).withMinute(0))
        r(3, "Plan the week", now.plusDays(7).withHour(8).withMinute(0), "FREQ=WEEKLY;BYDAY=MO")
        r(4, "Pick up dry cleaning", now.plusDays(3).withHour(17).withMinute(30))
        fun m(pkg: String, app: String, chat: String, text: String, mins: Long, pri: Boolean = true) =
            g.store.addMessage(Message(g.store.newId(), "k-$chat", pkg, app, chat, text, now.minusMinutes(mins).toMillis(), false, priority = pri, canReply = true))
        m("com.whatsapp", "WhatsApp", "Ada", "Are we still on for lunch?", 6)
        m("com.google.android.apps.messaging", "Messages", "Mum", "Call me when you're free", 35)
        m("org.telegram.messenger", "Telegram", "Tobi", "Slides are in the shared folder", 80)
    }

    @Test
    fun listingScreenshots() {
        seed()
        show()
        shot("screen-1-home")
        say("Remind me tomorrow at 9 to call the dentist")
        shot("screen-2-understood")
        rule.onNodeWithTag("confirm").performClick()
        rule.waitForIdle()
        shot("screen-3-done")
        rule.runOnIdle { tab = "upcoming" }
        shot("screen-4-upcoming")
        rule.runOnIdle { tab = "inbox" }
        shot("screen-5-inbox")
        rule.runOnIdle { tab = "home"; theme = "dark"; g.prefs.choosePalette("ocean") }
        shot("screen-6-dark-ocean")
        rule.runOnIdle { theme = "light"; g.prefs.choosePalette("green"); g.prefs.chooseLanguage("es"); com.hapuya.android.core.I18n.apply("es"); g.session.clear() }
        shot("screen-7-spanish")
        rule.runOnIdle { g.prefs.chooseLanguage("") }
    }
}
