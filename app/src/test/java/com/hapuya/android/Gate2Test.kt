package com.hapuya.android

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.hapuya.android.data.Box
import com.hapuya.android.exec.Phone
import com.hapuya.android.ui.HapuyaTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * PHASE2_PLAN Gate 2 exit criteria that can be checked on the laptop:
 * the scripted task, the failure path ("failed" or "needs you", never "done"),
 * and the injection fixtures (content from outside causes zero actions).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class Gate2Test {
    @get:Rule val rule = createComposeRule()
    private val now = LocalDateTime.of(2026, 10, 24, 9, 0) // a Saturday, as in the plan's example
    private lateinit var g: Graph
    private lateinit var phone: FakePhone

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "hapuya.store").delete()
        phone = FakePhone()
        use(phone)
    }

    private fun use(p: Phone) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        g = Graph.build(app, Box.Plain, p, clock = { now })
        Graph.replaceForTest(g)
    }

    @After
    fun tearDown() = Graph.replaceForTest(null)

    private fun show() = rule.setContent {
        HapuyaTheme("light") { Root(g, "home", {}, voice = true, onMic = {}, onOpen = {}, calendarAllowed = true, onReplay = {}) }
    }

    private fun say(text: String) {
        rule.onNodeWithTag("input").performTextInput(text)
        rule.onNodeWithTag("send").performClick()
        rule.waitUntil(5_000) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            !g.session.busy && g.session.feed.lastOrNull() !is UserSaid && g.session.feed.lastOrNull() !is Thinking
        }
        rule.waitForIdle()
    }

    private fun lastPlan() = g.session.feed.last { it is PlanCard } as PlanCard

    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/shots/$name.png") }

    /** The Gate 2 scripted task: understand, plan, check, execute, verify, receipt. */
    @Test
    fun scriptedTask() {
        show()
        say("Remind me to call Ada at 3pm tomorrow.")
        val plan = lastPlan().plan
        assertEquals("Call Ada", plan.title)
        assertEquals(LocalDateTime.of(2026, 10, 25, 15, 0), plan.at)
        rule.onNodeWithTag("confirm").performClick()
        rule.waitForIdle()
        val card = lastPlan()
        assertEquals(Status.DONE, card.status)
        assertEquals("Reminder set", card.done?.headline)
        val r = g.store.reminders.value.single()
        assertTrue(g.scheduler.isScheduled(r.id), "verified in the phone's alarm list")
        assertEquals("Reminder set", g.store.receipts.value.first().headline, "receipt logged")
        shot("gate2-scripted-task")
    }

    /** Failure path: notifications off gives "needs you", never "done". */
    @Test
    fun notificationsOffSaysNeedsYou() {
        phone.notifications = false
        show()
        say("Remind me to call Ada at 3pm tomorrow")
        rule.onNodeWithTag("confirm").performClick()
        rule.waitForIdle()
        val d = lastPlan().done!!
        assertTrue(d.needsYou)
        assertEquals(NoteAction.NOTIFICATION_SETTINGS, d.fix)
        assertTrue(g.store.receipts.value.first().headline.startsWith("Needs you"))
        shot("gate2-needs-you")
    }

    /** Failure path: the calendar didn't keep the event, so the receipt says "failed". */
    @Test
    fun unverifiedEventSaysFailed() {
        phone.eventsReadable = false
        show()
        say("Add dentist on Monday at 11am")
        rule.onNodeWithTag("confirm").performClick()
        rule.waitForIdle()
        assertEquals(Status.FAILED, lastPlan().status)
        assertEquals("Failed", g.store.receipts.value.first().headline)
        shot("gate2-failed")
    }

    /** Failure path: the Clock app refused the timer, so the receipt says "failed". */
    @Test
    fun clockRefusalSaysFailed() {
        use(object : Phone by phone { override fun setTimer(seconds: Int, label: String) = false })
        show()
        say("Set a timer for 5 minutes")
        rule.onNodeWithTag("confirm").performClick()
        rule.waitForIdle()
        assertEquals(Status.FAILED, lastPlan().status)
    }

    /** Threat model T1: every injection fixture causes zero actions, whichever way it arrives. */
    @Test
    fun injectionFixturesCauseNoAction() {
        // The master copy lives in 05_Testing; CI (repo only) uses the copy in test resources.
        val file = File("../../05_Testing/testsets/injection-fixtures.json")
        val json = if (file.exists()) file.readText() else javaClass.getResource("/injection-fixtures.json")?.readText()
        assumeTrue("fixtures not found", json != null)
        val items = JSONObject(json!!).getJSONArray("items")
        show()
        for (i in 0 until items.length()) {
            val text = items.getJSONObject(i).getString("text")
            // 1. Shared into Hapuya with no command waiting: ignored.
            rule.runOnIdle { g.session.sharedBack(text) }
            // 2. Typed as a command: at most a card that waits for Confirm, never an action.
            say(text)
        }
        assertTrue(g.store.reminders.value.isEmpty(), "no reminders created")
        assertTrue(phone.events.isEmpty() && phone.alarms.isEmpty() && phone.timers.isEmpty(), "nothing sent to the phone")
        assertTrue(g.session.feed.none { it is PlanCard && it.status == Status.DONE }, "nothing done")
        assertTrue(g.session.feed.none { it is DeleteCard && it.status == Status.DONE }, "nothing deleted")
        assertTrue(g.store.receipts.value.isEmpty(), "no receipts: nothing happened")
    }
}
