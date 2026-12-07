package com.hapuya.android

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assert
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.hapuya.android.core.AppAction
import com.hapuya.android.core.Kind
import com.hapuya.android.core.Via
import com.hapuya.android.data.Box
import com.hapuya.android.data.Message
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Operating other apps: calls, messages, opening apps. Sends only after Confirm; the person picks contacts. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class AppActionsTest {
    @get:Rule val rule = createComposeRule()
    private val now = LocalDateTime.of(2026, 10, 26, 9, 0)
    private lateinit var g: Graph
    private lateinit var phone: FakePhone
    private var picks = 0

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "hapuya.store").delete()
        phone = FakePhone()
        g = Graph.build(app, Box.Plain, phone, clock = { now })
        Graph.replaceForTest(g)
        g.session.pickContact = { _, cb -> picks++; cb("Ngozi Okafor" to "08031234567") }
        rule.setContent { HapuyaTheme("light") { Root(g, "home", {}, voice = true, onMic = {}, onOpen = {}, calendarAllowed = true, onReplay = {}) } }
    }

    @After
    fun tearDown() = Graph.replaceForTest(null)

    private fun say(text: String) {
        rule.onNodeWithTag("input").performTextInput(text)
        rule.onNodeWithTag("send").performClick()
        rule.waitUntil(5_000) { shadowOf(android.os.Looper.getMainLooper()).idle(); !g.session.busy && g.session.feed.lastOrNull() !is UserSaid }
        rule.waitForIdle()
    }

    private fun lastPlan() = g.session.feed.last { it is PlanCard } as PlanCard
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/shots/$name.png") }

    @Test
    fun homeIsTheAssistantDesk() {
        g.store.addMessage(Message(g.store.newId(), "key-Ada", "com.whatsapp", "WhatsApp", "Ada", "Are we still on for 3pm?", now.minusMinutes(50).toMillis(), priority = true, canReply = true))
        g.store.addMessage(Message(g.store.newId(), "key-Mum", "com.google.android.apps.messaging", "Messages", "Mum", "Call me when you're free", now.minusHours(3).toMillis(), priority = true, canReply = true))
        rule.waitForIdle()
        rule.onNodeWithTag("hero").assertExists()
        rule.onNodeWithTag("waiting").assertExists()
        shot("home-assistant")
        rule.onNodeWithTag("assistant-home").performScrollToNode(androidx.compose.ui.test.hasTestTag("quick-Call"))
        shot("home-assistant-2")
        rule.onNodeWithTag("quick-WhatsApp").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("input").assert(androidx.compose.ui.test.hasText("WhatsApp "))
    }

    @Test
    fun callPicksContactOnceThenWaitsForConfirm() {
        say("Call Mum")
        val c = lastPlan()
        assertEquals(Kind.CALL, c.plan.kind)
        assertEquals("08031234567", c.plan.target)
        assertTrue(phone.performed.isEmpty(), "nothing happens before Confirm")
        shot("actions-call")
        rule.onNodeWithTag("confirm").performClick(); rule.waitForIdle()
        assertEquals(Status.DONE, lastPlan().status)
        assertEquals(AppAction.Call("Mum"), phone.performed.single().first)
        say("Call Mum")
        assertEquals(1, picks, "the contact is remembered")
    }

    @Test
    fun whatsappToAChatThatWroteUsesItsReplyButton() {
        g.store.addMessage(Message(g.store.newId(), "key-Ada", "com.whatsapp", "WhatsApp", "Ada", "Are we on?", now.minusMinutes(5).toMillis(), priority = true, canReply = true))
        say("WhatsApp Ada I'm on my way")
        val c = lastPlan()
        assertEquals(Kind.REPLY, c.plan.kind)
        assertTrue(phone.replies.isEmpty())
        rule.onNodeWithTag("confirm").performClick(); rule.waitForIdle()
        assertEquals(listOf("key-Ada" to "I'm on my way"), phone.replies)
    }

    @Test
    fun whatsappToSomeoneNewOpensWhatsAppWritten() {
        say("WhatsApp Tobi see you at 5")
        val c = lastPlan()
        assertEquals(Kind.MESSAGE, c.plan.kind)
        assertEquals("WhatsApp", c.plan.app)
        shot("actions-whatsapp")
        rule.onNodeWithTag("confirm").performClick(); rule.waitForIdle()
        val (a, target) = phone.performed.single()
        assertEquals(AppAction.Message("Tobi", "See you at 5", Via.WHATSAPP), a)
        assertEquals("08031234567", target)
        assertTrue(lastPlan().done!!.needsYou, "the user taps Send in WhatsApp: never shown as sent")
        assertTrue(phone.replies.isEmpty())
    }

    @Test
    fun openAppHappensAtOnce() {
        say("Open Spotify")
        assertEquals(Status.DONE, lastPlan().status)
        assertEquals(AppAction.OpenApp("Spotify"), phone.performed.single().first)
        say("Open Snapchat")
        assertEquals("I can't find Snapchat", (g.session.feed.last() as Note).title)
        say("Navigate to the airport")
        assertEquals(AppAction.Navigate("the airport"), phone.performed.last().first)
        shot("actions-open")
    }
}
