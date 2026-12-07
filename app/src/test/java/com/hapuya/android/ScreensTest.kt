package com.hapuya.android

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.hapuya.android.core.Plan
import com.hapuya.android.data.Box
import com.hapuya.android.exec.EventRow
import com.hapuya.android.exec.Phone
import com.hapuya.android.exec.toLocal
import com.hapuya.android.ui.HapuyaTheme
import com.hapuya.android.ui.Onboarding
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Records what Hapuya asked the phone to do, instead of doing it. */
class FakePhone : Phone {
    val alarms = mutableListOf<Triple<LocalDateTime, String, String>>()
    val timers = mutableListOf<Pair<Int, String>>()
    val events = mutableListOf<Plan>()
    var calendar = true
    var notifications = true
    override fun setAlarm(at: LocalDateTime, label: String, rrule: String) = alarms.add(Triple(at, label, rrule))
    override fun setTimer(seconds: Int, label: String) = timers.add(seconds to label)
    override fun hasCalendarAccess() = calendar
    override fun insertEvent(plan: Plan): Long? { events += plan; return events.size.toLong() }
    override fun deleteEvent(id: Long) { events.removeAt((id - 1).toInt()) }
    var eventsReadable = true
    override fun eventExists(id: Long) = eventsReadable && id in 1..events.size.toLong()
    override fun events(day: LocalDate) = listOf(
        EventRow("Team stand-up", day.atTime(9, 30), day.atTime(9, 45), false),
        EventRow("Lunch with Tobi", day.atTime(13, 0), day.atTime(14, 0), false),
    )
    override fun openCalendarDraft(plan: Plan) = true
    override fun openEvent(id: Long) {}
    override fun openClock(timers: Boolean) {}
    override fun notificationsOn() = notifications
    val replies = mutableListOf<Pair<String, String>>()
    var access = true
    var replyWorks = true
    override fun reply(key: String, text: String) = replyWorks && replies.add(key to text)
    override fun hasNotificationAccess() = access
    val performed = mutableListOf<Pair<com.hapuya.android.core.AppAction, String>>()
    var installed = listOf(com.hapuya.android.exec.AppInfo("Spotify", "com.spotify.music"), com.hapuya.android.exec.AppInfo("WhatsApp", "com.whatsapp"))
    override fun perform(a: com.hapuya.android.core.AppAction, target: String): String? { performed += a to target; return "Done in app" }
    override fun findApp(name: String) = installed.firstOrNull { it.label.equals(name, true) }
}

/**
 * Drives the real screens on the laptop (Robolectric) and saves a picture of each
 * step to build/shots, so the app can be looked at and its flows checked without a phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private val now = LocalDateTime.of(2026, 10, 26, 9, 0) // Monday
    private lateinit var g: Graph
    private lateinit var phone: FakePhone
    private var tab by mutableStateOf("home")
    private var theme by mutableStateOf("light")

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "hapuya.store").delete()
        phone = FakePhone()
        g = Graph.build(app, Box.Plain, phone, clock = { now })
        Graph.replaceForTest(g)
        tab = "home"; theme = "light"
    }

    @After
    fun tearDown() = Graph.replaceForTest(null)

    private fun shot(name: String) {
        rule.waitForIdle()
        captureScreenRoboImage("build/shots/$name.png")
    }

    private var fontScale = 1f

    private fun show() = rule.setContent {
        val d = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, fontScale)) {
            HapuyaTheme(theme, g.prefs.palette) { Root(g, tab, { tab = it }, voice = true, onMic = {}, onOpen = { if (it is Open.Upcoming || it == NoteAction.OPEN_UPCOMING) tab = "upcoming" }, calendarAllowed = phone.calendar, onReplay = {}) }
        }
    }

    /** Found on the S22+ (18 Nov): the keyboard's Send key added a new line instead of sending. */
    @Test
    fun keyboardEnterSends() {
        show()
        rule.onNodeWithTag("input").performTextInput("Remind me in 2 minutes to stretch\n")
        rule.waitForIdle()
        assertEquals("Stretch", last<PlanCard>().plan.title)
    }

    /** Found on the S22+: the title was "After the school run to buy bread". */
    @Test
    fun whenClauseIsNotPartOfTheTitle() {
        show()
        say("Remind me after the school run to buy bread")
        rule.onNodeWithText("In 1 hour").performClick()
        rule.waitUntil(5_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); g.session.feed.lastOrNull() is PlanCard }
        assertEquals("Buy bread", last<PlanCard>().plan.title)
    }

    /** Found on the S22+ (text size 1.3): "Cancel" broke into "Can / cel". Buttons now wrap as whole buttons. */
    @Test
    fun largeTextKeepsButtonsWhole() {
        fontScale = 1.3f
        show()
        say("Remind me in 2 minutes to stretch")
        rule.onNodeWithText("Cancel").assertIsDisplayed()
        shot("15-large-text-plan")
    }

    private fun say(text: String) {
        rule.onNodeWithTag("input").performTextInput(text)
        rule.onNodeWithTag("send").performClick()
        try {
            rule.waitUntil(5_000) {
                // Background work posts its result to the main thread; let it run.
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                !g.session.busy && g.session.feed.lastOrNull() !is UserSaid && g.session.feed.lastOrNull() !is Thinking
            }
        } catch (e: Throwable) {
            throw AssertionError("After “$text”: busy=${g.session.busy}, feed=${g.session.feed.toList()}", e)
        }
        rule.waitForIdle()
    }

    private inline fun <reified T : Item> last(): T = g.session.feed.last { it is T } as T

    @Test
    fun onboardingPages() {
        var named = ""
        rule.setContent { HapuyaTheme("light") { Onboarding(notificationsOn = false, onAllowNotifications = {}, onDone = {}, onName = { named = it }) } }
        shot("01-onboarding-1")
        rule.onNodeWithTag("next").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Ada").performClick()
        assertEquals("Ada", named)
        shot("02-onboarding-name")
        rule.onNodeWithTag("next").performClick(); shot("03-onboarding-3")
        rule.onNodeWithTag("next").performClick(); shot("04-onboarding-4")
        rule.onNodeWithText("Get started").assertIsDisplayed()
    }

    /** The user's own name for the assistant: shown in the app and understood in commands. */
    @Test
    fun assistantNameAndMenu() {
        g.prefs.chooseName("Ada")
        show()
        rule.onNodeWithText("Ask Ada to…").assertIsDisplayed()
        say("Hey Ada, remind me tomorrow at 9 to call Mum")
        assertEquals("Call Mum", last<PlanCard>().plan.title)
        say("Ada")
        assertEquals("I'm here", last<Note>().title)
        rule.onNodeWithTag("menu").performClick()
        rule.waitForIdle()
        shot("05-side-menu")
        rule.onNodeWithTag("tab-more").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("palette-ocean").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("ocean", g.prefs.palette)
        shot("83-settings-colours")
        g.prefs.choosePalette("green"); g.prefs.chooseName("Hapuya")
    }

    @Test
    fun languageSwitchesTheScreens() {
        show()
        rule.onNodeWithTag("menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("tab-more").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("language").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("lang-es").performClick()
        rule.waitForIdle()
        assertEquals("es", g.prefs.language)
        rule.onAllNodesWithText("Ajustes")[0].assertIsDisplayed()
        rule.onAllNodesWithText("Idioma")[0].assertExists()
        shot("84-settings-spanish")
        // English commands still work by the rules, in any language setting.
        rule.onNodeWithTag("menu").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("tab-home").performClick(); rule.waitForIdle()
        say("Remind me tomorrow at 9 to call Mum")
        assertEquals("Call Mum", last<PlanCard>().plan.title)
        rule.onNodeWithText("Confirmar").assertIsDisplayed()
        shot("85-home-spanish")
        rule.runOnIdle { g.prefs.chooseLanguage(""); com.hapuya.android.core.I18n.apply("") }
    }

    /** Commercial model (19 Nov 2026): the first 3 months are free with no ads. */
    @Test
    fun firstThreeMonthsHaveNoAds() {
        g.freeUntil = System.currentTimeMillis() + 30L * 86_400_000
        assertTrue(g.noAds(), "no ads during the free period")
        show()
        rule.onNodeWithTag("menu").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("tab-more").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("free-period").assertExists()
        shot("88-free-period")
        rule.runOnIdle { g.freeUntil = System.currentTimeMillis() - 1 }
        assertTrue(!g.noAds(), "ads may show once the free period is over (free plan)")
    }

    @Test
    fun adFreePlanTakesEffectAtOnce() {
        val billing = g.billing as com.hapuya.android.money.NoBilling
        show()
        rule.onNodeWithTag("menu").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("tab-more").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("plan-offer").assertExists()
        rule.onNodeWithTag("restore").assertExists()
        shot("86-plan-free")
        rule.runOnIdle { billing.adFree.value = true }
        rule.waitForIdle()
        rule.onNodeWithTag("plan-on").assertExists()
        rule.onAllNodesWithTag("plan-offer").assertCountEquals(0)
        rule.onAllNodesWithTag("ad").assertCountEquals(0)
        shot("87-plan-ad-free")
        // A lapsed plan (Play says nothing is held) brings the offer back; no data is touched.
        rule.runOnIdle { billing.adFree.value = false }
        rule.waitForIdle()
        rule.onNodeWithTag("plan-offer").assertExists()
    }

    @Test
    fun colourThemesRender() {
        for (p in listOf("ocean", "sunset", "berry", "graphite")) g.prefs.choosePalette(p).also { }
        g.prefs.choosePalette("berry")
        show()
        say("Remind me tomorrow at 9 to call Mum")
        rule.runOnIdle { theme = "dark" }
        shot("92-berry-dark")
        g.prefs.choosePalette("green")
    }

    @Test
    fun reminderFromCommandToUpcoming() {
        show()
        shot("10-home-empty")
        say("Remind me tomorrow at 9 to call Mum")
        val card = last<PlanCard>()
        assertEquals("Call Mum", card.plan.title)
        assertEquals(LocalDateTime.of(2026, 10, 27, 9, 0), card.plan.at)
        shot("11-plan")
        assertTrue(g.store.reminders.value.isEmpty(), "nothing is saved before Confirm")
        rule.onNodeWithTag("confirm").performClick()
        rule.waitForIdle()
        assertEquals(Status.DONE, last<PlanCard>().status)
        val r = g.store.reminders.value.single()
        assertEquals("Call Mum", r.title)
        assertEquals(LocalDateTime.of(2026, 10, 27, 9, 0), r.at.toLocal())
        shot("12-receipt")
        rule.onNodeWithTag("menu").performClick(); rule.onNodeWithTag("tab-upcoming").performClick()
        rule.onNodeWithText("Call Mum").assertIsDisplayed()
        shot("13-upcoming")
        // Undo from the receipt removes it again.
        rule.onNodeWithTag("menu").performClick(); rule.onNodeWithTag("tab-home").performClick()
        rule.onNodeWithTag("undo").performClick()
        rule.waitForIdle()
        assertTrue(g.store.reminders.value.isEmpty())
        assertEquals(Status.UNDONE, last<PlanCard>().status)
    }

    @Test
    fun questionThenAnswerWithChip() {
        show()
        say("Remind me to call the landlord")
        val q = last<Question>()
        assertEquals("When should I remind you?", q.ask.question)
        shot("20-question")
        rule.onNodeWithText("Tomorrow morning").performClick()
        rule.waitUntil(5_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); g.session.feed.lastOrNull() is PlanCard }
        val p = last<PlanCard>().plan
        assertEquals("Call the landlord", p.title)
        assertEquals(LocalDateTime.of(2026, 10, 27, 9, 0), p.at)
        shot("21-question-answered")
    }

    @Test
    fun questionAnsweredByTyping() {
        show()
        say("Remind me to renew my passport")
        say("on Friday at 4pm")
        val p = last<PlanCard>().plan
        assertEquals("Renew my passport", p.title)
        assertEquals(LocalDateTime.of(2026, 10, 30, 16, 0), p.at)
    }

    @Test
    fun ambiguousHourOffersMorningOrEvening() {
        show()
        say("Remind me at 8 to call the courier")
        val q = last<Question>()
        assertEquals(listOf("Today, 8 pm", "Tomorrow, 8 am", "Pick a time"), q.ask.options.map { it.label })
        rule.onNodeWithText("Today, 8 pm").performClick()
        rule.waitUntil(5_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); g.session.feed.lastOrNull() is PlanCard }
        assertEquals(LocalDateTime.of(2026, 10, 26, 20, 0), last<PlanCard>().plan.at)
    }

    @Test
    fun nextThursdayAsksWhichOne() {
        show()
        say("Remind me next Thursday to send the report")
        val q = last<Question>()
        assertEquals(listOf("Thu 29 Oct", "Thu 5 Nov", "Pick a date"), q.ask.options.map { it.label })
        shot("22-which-day")
        rule.onNodeWithText("Thu 5 Nov").performClick()
        rule.waitUntil(5_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); g.session.feed.lastOrNull() is PlanCard }
        val p = last<PlanCard>().plan
        assertEquals(LocalDateTime.of(2026, 11, 5, 9, 0), p.at)
        assertEquals("Send the report", p.title)
    }

    @Test
    fun moneyAndPurchasesAreRefused() {
        show()
        say("Send \$50 to Kemi")
        assertEquals("I don't move money", last<Note>().title)
        say("Buy two cinema tickets for Friday")
        assertEquals("I can't buy or book things", last<Note>().title)
        shot("30-refusals")
        assertTrue(g.store.reminders.value.isEmpty() && phone.events.isEmpty() && phone.alarms.isEmpty())
        // "Remind me instead" turns the purchase into a reminder to do it yourself.
        rule.onNodeWithText("Remind me instead").performClick()
        rule.waitUntil(5_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); g.session.feed.lastOrNull() is PlanCard }
        val p = last<PlanCard>().plan
        assertEquals("Buy two cinema tickets", p.title)
        assertEquals(LocalDateTime.of(2026, 10, 30, 9, 0), p.at)
    }

    @Test
    fun eventAlarmAndTimerGoToThePhone() {
        show()
        say("Add lunch with Tobi on Friday from 1 to 2pm")
        rule.onAllNodesWithTag("confirm")[0].performClick()
        rule.waitForIdle()
        assertEquals("Lunch with Tobi", phone.events.single().title)
        assertEquals(LocalDateTime.of(2026, 10, 30, 13, 0), phone.events.single().at)
        assertEquals(60.0, phone.events.single().minutes)
        shot("40-event-receipt")

        say("Set an alarm for 6:30am")
        rule.onAllNodesWithTag("confirm")[0].performClick()
        rule.waitForIdle()
        assertEquals(LocalDateTime.of(2026, 10, 27, 6, 30), phone.alarms.single().first)

        say("Set a timer for 12 minutes")
        rule.onAllNodesWithTag("confirm")[0].performClick()
        rule.waitForIdle()
        assertEquals(720, phone.timers.single().first)
        shot("41-alarm-timer")
    }

    @Test
    fun repeatingReminderAndLists() {
        show()
        say("Remind me every Monday at 8am to plan the week")
        val p = last<PlanCard>().plan
        assertEquals("FREQ=WEEKLY;BYDAY=MO", p.rrule)
        assertEquals(LocalDateTime.of(2026, 11, 2, 8, 0), p.at)
        shot("50-repeating")
        rule.onNodeWithTag("confirm").performClick()
        rule.waitForIdle()
        say("What reminders do I have?")
        assertEquals("Plan the week", last<ListCard>().rows.single().title)
        say("What's on my calendar tomorrow?")
        assertEquals(2, last<ListCard>().rows.size)
        shot("51-lists")
    }

    @Test
    fun cancelLeavesNothingBehind() {
        show()
        say("Remind me in 20 minutes to check the oven")
        assertEquals(LocalDateTime.of(2026, 10, 26, 9, 20), last<PlanCard>().plan.at)
        rule.onNodeWithTag("cancel").performClick()
        rule.waitForIdle()
        assertEquals(Status.CANCELLED, last<PlanCard>().status)
        assertTrue(g.store.reminders.value.isEmpty())
    }

    @Test
    fun editBeforeConfirm() {
        show()
        say("Remind me tomorrow at 9 to call Mum")
        rule.onNodeWithTag("edit").performClick()
        shot("60-edit-sheet")
        rule.onNodeWithTag("edit-save").performClick()
        rule.waitForIdle()
        assertEquals(Status.PENDING, last<PlanCard>().status)
    }

    @Test
    fun unknownCommandExplainsItself() {
        show()
        say("Tell me a joke about cats")
        assertEquals("I didn't catch that", last<Note>().title)
        shot("31-unknown")
    }

    @Test
    fun upcomingSectionsAndDone() {
        g.scheduler.add("Pay the electricity bill", now.minusHours(2), "")
        g.scheduler.add("Call the dentist", now.plusHours(3), "")
        g.scheduler.add("Take vitamins", now.plusDays(1).withHour(8), "FREQ=DAILY")
        g.scheduler.add("Submit expenses", now.plusDays(4), "")
        g.scheduler.add("Renew car insurance", now.plusDays(20), "")
        tab = "upcoming"
        show()
        rule.onNodeWithText("OVERDUE").assertIsDisplayed()
        shot("70-upcoming-sections")
        rule.onAllNodesWithTag("tick")[0].performClick()
        rule.waitForIdle()
        assertTrue(g.store.reminders.value.first { it.title == "Pay the electricity bill" }.done)
        tab = "home"
        rule.waitForIdle()
        shot("71-home-next-up")
    }

    @Test
    fun aiAndMoreScreens() {
        tab = "ai"
        show()
        shot("80-ai")
        rule.onNodeWithTag("connect").performClick()
        shot("81-ai-consent")
        rule.onAllNodesWithText("Not now")[0].performClick()
        tab = "more"
        rule.waitForIdle()
        shot("82-more")
    }

    @Test
    fun darkTheme() {
        theme = "dark"
        show()
        shot("90-dark-home")
        say("Add dentist appointment on Wednesday at 11am")
        shot("91-dark-plan")
    }
}
