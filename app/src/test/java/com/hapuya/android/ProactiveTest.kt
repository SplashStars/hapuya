package com.hapuya.android

import com.hapuya.android.data.Message
import com.hapuya.android.data.Receipt
import com.hapuya.android.exec.FollowUps
import com.hapuya.android.exec.MEETING_LINK
import com.hapuya.android.exec.Meeting
import com.hapuya.android.exec.MeetingAlerts
import com.hapuya.android.exec.toMillis
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Meeting heads-ups and follow-up nudges: when they fire, and when they stay quiet. */
@RunWith(RobolectricTestRunner::class)
class ProactiveTest {
    private val now = LocalDateTime.of(2026, 10, 26, 9, 0)

    private fun meeting(id: Long, h: Int, m: Int, link: String = "") = Meeting(id, "M$id", now.withHour(h).withMinute(m), now.withHour(h).withMinute(m).plusMinutes(30), "", link)

    @Test
    fun nextMeetingAlertsTenMinutesBefore() {
        val list = listOf(meeting(2, 14, 0), meeting(1, 10, 30))
        val (m, at) = MeetingAlerts.next(list, now, 10, emptySet())!!
        assertEquals(1, m.id)
        assertEquals(now.withHour(10).withMinute(20), at)
        // Already alerted: move on to the next one.
        assertEquals(2, MeetingAlerts.next(list, now, 10, setOf(MeetingAlerts.key(m)))!!.first.id)
        // Starting in 5 minutes: alert straight away, not in the past.
        val soon = listOf(meeting(3, 9, 5))
        assertTrue(MeetingAlerts.next(soon, now, 10, emptySet())!!.second > now)
        assertNull(MeetingAlerts.next(listOf(meeting(4, 8, 0)), now, 10, emptySet()))
    }

    @Test
    fun findsVideoLinks() {
        val d = "Join: https://meet.google.com/abc-defg-hij (dial-in below)"
        assertEquals("https://meet.google.com/abc-defg-hij", MEETING_LINK.find(d)?.value)
        assertEquals("https://us02web.zoom.us/j/123456?pwd=x", MEETING_LINK.find("Zoom https://us02web.zoom.us/j/123456?pwd=x")?.value)
        assertNull(MEETING_LINK.find("Office, 3rd floor"))
    }

    private fun msg(chat: String, minsAgo: Long, key: String = "k-$chat", canReply: Boolean = true, read: Boolean = false) =
        Message(chat.hashCode().toLong(), key, "com.whatsapp", "WhatsApp", chat, "Hi?", now.minusMinutes(minsAgo).toMillis(), read, priority = true, canReply = canReply)

    @Test
    fun followUpsOnlyForChatsStillWaiting() {
        val ms = listOf(msg("Ada", 180), msg("Tobi", 30), msg("Mum", 300, read = true), msg("Bank", 240, canReply = false), msg("Kemi", 200, key = "gone"))
        val active = setOf("k-Ada", "k-Tobi", "k-Mum", "k-Bank")
        val due = FollowUps.due(ms, emptyList(), now.toMillis(), active, emptySet(), now.hour)
        assertEquals(listOf("Ada"), due.map { it.conversation }, "Tobi is recent, Mum read, Bank can't be answered, Kemi's notification is gone")
        // Once nudged, never again for the same message.
        assertTrue(FollowUps.due(ms, emptyList(), now.toMillis(), active, setOf("com.whatsapp|Ada|${ms[0].time}"), now.hour).isEmpty())
        // Already answered from Hapuya.
        val sent = listOf(Receipt(1, now.minusMinutes(60).toMillis(), "Sent", "To Ada on WhatsApp: “yes”", "", "You"))
        assertTrue(FollowUps.due(ms, sent, now.toMillis(), active, emptySet(), now.hour).isEmpty())
        // Quiet at night.
        assertTrue(FollowUps.due(ms, emptyList(), now.toMillis(), active, emptySet(), 23).isEmpty())
    }
}
