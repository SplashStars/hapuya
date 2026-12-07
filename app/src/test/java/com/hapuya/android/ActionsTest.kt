package com.hapuya.android

import com.hapuya.android.core.Actions
import com.hapuya.android.core.AppAction
import com.hapuya.android.core.Setting
import com.hapuya.android.core.Via
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** App commands: what Hapuya reads from everyday words, and what it leaves to the reminder rules. */
class ActionsTest {
    private fun p(s: String, known: List<String> = emptyList()) = Actions.parse(s, known)

    @Test
    fun calls() {
        assertEquals(AppAction.Call("Mum"), p("Call Mum"))
        assertEquals(AppAction.Call("Mum"), p("Please call my Mum"))
        assertEquals(AppAction.Call("Tobi"), p("Give Tobi a call"))
        assertEquals(AppAction.Call("0803 123 4567"), p("dial 0803 123 4567"))
        assertEquals(AppAction.Call("Ada"), p("Can you ring Ada for me?"))
        assertEquals(AppAction.Message("Tobi", "", Via.WHATSAPP), p("Call Tobi on WhatsApp"))
        assertNull(p("Callback settings"), "word must be 'call', not a prefix")
    }

    @Test
    fun messages() {
        assertEquals(AppAction.Message("Tobi", "I'm on my way", Via.WHATSAPP), p("WhatsApp Tobi I'm on my way"))
        assertEquals(AppAction.Message("Tobi", "I'm on my way", Via.WHATSAPP), p("Send a WhatsApp to Tobi saying I'm on my way"))
        assertEquals(AppAction.Message("Ada", "Running 10 minutes late", Via.WHATSAPP), p("Message Ada on WhatsApp: running 10 minutes late"))
        assertEquals(AppAction.Message("Mum", "I'll be home at 8", Via.ANY), p("Text Mum that I'll be home at 8"))
        assertEquals(AppAction.Message("Mum", "I'm late", Via.ANY), p("Let Mum know I'm late"))
        assertEquals(AppAction.Message("Mum", "Dinner is ready", Via.ANY), p("Tell Mum dinner is ready"))
        assertEquals(AppAction.Message("John Smith", "Meeting moved", Via.SMS), p("SMS John Smith meeting moved", listOf("John Smith")))
        assertNull(p("Text Mum tomorrow at 9 happy birthday"), "a message for later is a reminder")
    }

    @Test
    fun email() {
        assertEquals(AppAction.Email("John", "The report", ""), p("Email John about the report"))
        assertEquals(AppAction.Email("ada@example.com", "", "See you Monday"), p("Send an email to ada@example.com saying see you Monday"))
    }

    @Test
    fun mapsSearchMusic() {
        assertEquals(AppAction.Navigate("the airport"), p("Navigate to the airport"))
        assertEquals(AppAction.Navigate("Lekki Phase 1"), p("Take me to Lekki Phase 1"))
        assertEquals(AppAction.Navigate("pharmacy", nearby = true), p("Find a pharmacy near me"))
        assertEquals(AppAction.Navigate("petrol station", nearby = true), p("Where is the nearest petrol station"))
        assertEquals(AppAction.Search("flights to Lagos"), p("Search for flights to Lagos"))
        assertEquals(AppAction.Search("weather in Toronto"), p("Google weather in Toronto"))
        assertEquals(AppAction.Play("Burna Boy", "Spotify"), p("Play Burna Boy on Spotify"))
        assertEquals(AppAction.Play("jazz", ""), p("Play some jazz"))
    }

    @Test
    fun phoneControls() {
        assertEquals(AppAction.Torch(true), p("Turn on the torch"))
        assertEquals(AppAction.Torch(false), p("flashlight off"))
        assertEquals(AppAction.Camera(video = false, selfie = true), p("Take a selfie"))
        assertEquals(AppAction.Camera(video = true), p("Record a video"))
        assertEquals(AppAction.OpenSetting(Setting.WIFI), p("Turn on wifi"))
        assertEquals(AppAction.OpenSetting(Setting.BLUETOOTH), p("Switch bluetooth off"))
        assertEquals(AppAction.OpenSetting(Setting.DND), p("Put my phone on silent"))
        assertEquals(AppAction.Volume(1), p("Turn the volume up"))
        assertEquals(AppAction.Volume(-1), p("quieter"))
    }

    @Test
    fun openApps() {
        assertEquals(AppAction.OpenApp("Spotify"), p("Open Spotify"))
        assertEquals(AppAction.OpenApp("google maps"), p("Launch the google maps app"))
        assertEquals(AppAction.Camera(video = false), p("Open camera"))
    }

    @Test
    fun leavesTheRestToTheBrain() {
        for (s in listOf(
            "Remind me tomorrow at 9 to call Mum", "Set an alarm for 6:30am", "Set a timer for 10 minutes",
            "Add lunch with Tobi on Friday at 1pm", "What's on today", "Open Upcoming", "Hello",
            "Tell me a joke about cats", "Let me know the weather", "Message me later",
        )) assertNull(p(s), s)
    }
}
