package com.hapuya.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hapuya.android.core.Actions
import com.hapuya.android.core.AppAction
import com.hapuya.android.core.Fmt
import com.hapuya.android.core.Via
import com.hapuya.android.core.Kind
import com.hapuya.android.core.ListOf
import com.hapuya.android.core.Option
import com.hapuya.android.core.Plan
import com.hapuya.android.core.Reply
import com.hapuya.android.core.Understood
import com.hapuya.android.core.Why
import com.hapuya.android.data.Reminder
import com.hapuya.android.exec.secondsOf
import com.hapuya.android.exec.toLocal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

enum class Status { PENDING, WORKING, DONE, CANCELLED, FAILED, UNDONE }
enum class Tone { INFO, BLOCKED, PROBLEM }

/** What the user can do from a note. */
enum class NoteAction(val label: String) {
    OPEN_CLOCK("Open Clock"), CONNECT_AI("Connect an AI"), ASK_AI_APP("Ask an AI app"), REMIND_INSTEAD("Remind me instead"),
    NOTIFICATION_SETTINGS("Turn on notifications"), OPEN_UPCOMING("Open Upcoming"),
    NOTIFICATION_ACCESS("Allow notification access"), OPEN_INBOX("Open Inbox"),
}

sealed interface Undo {
    data class OfReminder(val id: Long) : Undo
    data class OfEvent(val id: Long) : Undo
}

sealed interface Open {
    data object Alarms : Open
    data object Timers : Open
    data class Event(val id: Long) : Open
    data object Upcoming : Open
}

/** The receipt: what was done, in plain words. */
/**
 * The receipt: what was done, in plain words. [needsYou] marks a result that only half
 * worked (Gate 2: never say "done" when it isn't); [fix] is the one tap that sorts it.
 */
data class Done(
    val headline: String, val detail: String, val undo: Undo? = null, val open: Open? = null, val warning: String = "",
    val needsYou: Boolean = false, val fix: NoteAction? = null,
)

/** How a reply was reached, for "How I understood this". */
data class How(val engine: String, val ms: Long, val aiSaid: String = "", val note: String = "")

data class Row(val title: String, val sub: String)

sealed interface Item { val id: Long }
data class UserSaid(override val id: Long, val text: String) : Item
data class Thinking(override val id: Long, val label: String) : Item
data class PlanCard(override val id: Long, val plan: Plan, val how: How, val status: Status = Status.PENDING, val done: Done? = null, val error: String = "") : Item
data class Question(override val id: Long, val ask: Reply.Ask, val how: How, val answered: String? = null) : Item
data class Note(override val id: Long, val tone: Tone, val title: String, val detail: String, val actions: List<NoteAction> = emptyList(), val command: String = "", val how: How? = null) : Item
data class ListCard(override val id: Long, val title: String, val rows: List<Row>, val empty: String, val open: Open? = null) : Item
data class DeleteCard(override val id: Long, val reminder: Reminder, val status: Status = Status.PENDING) : Item

/**
 * One conversation with Hapuya: the feed on the Home screen and everything the
 * user can do in it. Nothing is created, changed or deleted without a tap on
 * Confirm (CLAUDE.md: confirm before any high-impact action; here, before any action).
 */
class Session(private val g: Graph, private val scope: CoroutineScope) {
    val feed = mutableStateListOf<Item>()
    var busy by mutableStateOf(false)
        private set
    /** A command handed to an AI app; its answer is expected back through Share. */
    var waitingForApp by mutableStateOf<String?>(null)
        private set

    /** Set by the screen: asks the user for calendar access, then calls back. */
    var requestCalendar: ((onResult: (Boolean) -> Unit) -> Unit)? = null
    /** Set by the screen: carries out a [NoteAction] or [Open] that needs the Activity. */
    var navigate: ((Any) -> Unit)? = null
    /** Set by the screen: opens the Contact Picker (phone numbers, or email addresses) and returns name and value. */
    var pickContact: ((email: Boolean, onResult: (Pair<String, String>?) -> Unit) -> Unit)? = null
    /** Set by the screen: asks for one runtime permission, then calls back. */
    var requestPermission: ((permission: String, onResult: (Boolean) -> Unit) -> Unit)? = null

    /** Hapuya asks for the call permission once; after that a "no" means the dialler opens instead. */
    private var askedCall = false
    private var seq = 0L
    private fun nextId() = ++seq
    private fun today(): LocalDate = g.brain.now().toLocalDate()

    private fun replace(id: Long, with: Item) {
        val i = feed.indexOfFirst { it.id == id }
        if (i >= 0) feed[i] = with
    }

    private inline fun <reified T : Item> find(id: Long): T? = feed.firstOrNull { it.id == id } as? T

    private fun openQuestion(): Question? = (feed.lastOrNull() as? Question)?.takeIf { it.answered == null }

    /**
     * Commands may start with the assistant's name ("Ada, remind me…", "Hey Ada set a timer").
     * The name is taken off before the command is read. "Hapuya" always works too.
     */
    fun withoutName(text: String): String {
        val names = listOf(g.prefs.name, "Hapuya").filter { it.isNotBlank() }.distinct().joinToString("|") { Regex.escape(it) }
        val r = Regex("""^\s*(?:(?:hey|hi|hello|ok|okay|yo)[\s,]+)?(?:$names)(?![\p{L}\p{N}])[\s,:;!.\-]*""", RegexOption.IGNORE_CASE)
        return text.replace(r, "").trim()
    }

    fun submit(text: String) {
        val raw = text.trim()
        if (raw.isEmpty() || busy) return
        val q = openQuestion()
        feed += UserSaid(nextId(), raw)
        val said = withoutName(raw)
        if (said.isEmpty()) {
            feed += Note(nextId(), Tone.INFO, "I'm here", "What can I do for you? For example “Remind me tomorrow at 9 to call Mum”.")
            return
        }
        if (q == null && (replyCommand(said) || actionCommand(said))) return
        if (q != null) {
            replace(q.id, q.copy(answered = said))
            run(g.brain.combine(q.ask, said))
        } else run(said)
    }

    private fun run(command: String) {
        // Most commands: the rules answer at once, on this thread.
        val quick = runCatching { g.brain.quick(command) }.getOrNull()
        if (quick != null) { show(quick, command); return }
        busy = true
        val thinkingId = nextId()
        scope.launch {
            val u = try {
                withContext(Dispatchers.Default) {
                    g.brain.understand(command) { name ->
                        scope.launch { if (feed.none { it.id == thinkingId }) feed += Thinking(thinkingId, "Asking $name…") }
                    }
                }
            } catch (e: Exception) {
                Understood(Reply.Refused(Why.UNKNOWN), "On-phone rules", 0, note = e.message.orEmpty())
            }
            feed.removeAll { it.id == thinkingId }
            show(u, command)
            busy = false
        }
    }

    private fun show(u: Understood, command: String) {
        val how = How(u.engine, u.ms, u.aiSaid, u.note)
        when (val r = u.reply) {
            is Reply.Confirm -> feed += PlanCard(nextId(), r.plan, how)
            is Reply.Ask -> feed += Question(nextId(), r, how)
            is Reply.Refused -> feed += refusal(r.why, command, how)
            is Reply.ShowList -> list(r)
            is Reply.DeleteReminder -> delete(r)
        }
    }

    private fun refusal(why: Why, command: String, how: How): Note = when (why) {
        Why.MONEY -> Note(nextId(), Tone.BLOCKED, "I don't move money", "Hapuya never sends payments or transfers. Please use your banking app for this.", how = how)
        Why.COMMERCE -> Note(
            nextId(), Tone.BLOCKED, "I can't buy or book things",
            "Hapuya doesn't make purchases or bookings. I can remind you to do it yourself.",
            listOf(NoteAction.REMIND_INSTEAD), command, how,
        )
        Why.CLOCK_APP -> Note(nextId(), Tone.INFO, "Change that in the Clock app", "I can set new alarms, but changing an existing one happens in your Clock app.", listOf(NoteAction.OPEN_CLOCK), how = how)
        Why.NOT_YET -> Note(
            nextId(), Tone.INFO, "I can't do that yet",
            "This version sets reminders, calendar events, alarms and timers, and shows what's coming up. Moving or editing existing items comes later.",
            listOf(NoteAction.OPEN_UPCOMING), how = how,
        )
        Why.UNKNOWN -> Note(
            nextId(), Tone.INFO, "I didn't catch that",
            "Try something like “Remind me tomorrow at 9 to call Mum” or “Set a timer for 10 minutes”.",
            buildList {
                if (!g.ai.allowed.value) add(NoteAction.CONNECT_AI)
                if (g.ai.apps.value.isNotEmpty()) add(NoteAction.ASK_AI_APP)
            },
            command, how,
        )
    }

    // --- questions ---

    fun answer(questionId: Long, option: Option) {
        val q = find<Question>(questionId) ?: return
        val cmd = option.command ?: return
        if (busy) return
        replace(q.id, q.copy(answered = option.label))
        feed += UserSaid(nextId(), option.label)
        run(cmd)
    }

    /** The user chose a date and time with the pickers. */
    fun picked(questionId: Long, at: LocalDateTime) {
        val q = find<Question>(questionId) ?: return
        val draft = q.ask.draft ?: return
        replace(q.id, q.copy(answered = Fmt.dateTime(at, today())))
        feed += UserSaid(nextId(), Fmt.dateTime(at, today()))
        feed += PlanCard(nextId(), draft.copy(at = at, day = null), q.how)
    }

    // --- plans ---

    fun edit(planId: Long, plan: Plan) {
        val c = find<PlanCard>(planId) ?: return
        if (c.status == Status.PENDING || c.status == Status.FAILED) replace(planId, c.copy(plan = plan, status = Status.PENDING, error = ""))
    }

    fun cancel(planId: Long) {
        val c = find<PlanCard>(planId) ?: return
        if (c.status == Status.PENDING || c.status == Status.FAILED) replace(planId, c.copy(status = Status.CANCELLED))
    }

    fun confirm(planId: Long) {
        val c = find<PlanCard>(planId) ?: return
        if (c.status != Status.PENDING && c.status != Status.FAILED) return
        val p = c.plan
        replace(planId, c.copy(status = Status.WORKING, error = ""))
        fun finish(d: Done?) {
            val now = find<PlanCard>(planId) ?: return
            if (d == null) {
                g.store.log("Failed", "${p.title} · nothing was changed", p.command, c.how.engine)
                replace(planId, now.copy(status = Status.FAILED, error = "That didn't work. Nothing was changed."))
            } else {
                g.store.log((if (d.needsYou) "Needs you: " else "") + d.headline, d.detail, p.command, c.how.engine)
                replace(planId, now.copy(status = Status.DONE, done = d))
            }
        }
        when (p.kind) {
            Kind.REMINDER -> finish(remind(p))
            Kind.REPLY -> finish(sendReply(p))
            Kind.CALL -> {
                val perm = android.Manifest.permission.CALL_PHONE
                val ask = requestPermission
                if (!g.phone.canCall() && ask != null && !askedCall) { askedCall = true; ask(perm) { finish(inOtherApp(p)) } }
                else finish(inOtherApp(p))
            }
            Kind.MESSAGE, Kind.EMAIL, Kind.OPEN -> finish(inOtherApp(p))
            Kind.TIMER -> finish(timer(p))
            Kind.ALARM -> finish(alarm(p))
            Kind.EVENT -> {
                if (g.phone.hasCalendarAccess()) finish(event(p))
                else requestCalendar?.invoke { granted -> finish(if (granted) event(p) else draftEvent(p)) } ?: finish(draftEvent(p))
            }
        }
    }

    // --- replies (PRD F4) ---

    /** "Reply to Ada: running 10 minutes late" -> a reply card for Ada's chat. True if handled. */
    private fun replyCommand(said: String): Boolean {
        val m = REPLY.matchEntire(said) ?: return false
        val who = m.groupValues[1].trim().trim('"', '“', '”')
        val body = m.groupValues[2].trim().trim('"', '“', '”')
        if (who.isEmpty() || body.isEmpty()) return false
        val how = How("On-phone rules", 0)
        val strict = Regex("^\\s*(?:please\\s+)?(?:reply|answer)\\b", RegexOption.IGNORE_CASE).containsMatchIn(said)
        if (!g.phone.hasNotificationAccess()) {
            if (!strict) return false
            feed += Note(nextId(), Tone.INFO, "I need notification access to reply", "Turn on notification access and Hapuya can answer chats through their own reply button.", listOf(NoteAction.NOTIFICATION_ACCESS), how = how)
            return true
        }
        val chats = g.store.messages.value.filter { it.conversation.contains(who, ignoreCase = true) }
        val chat = chats.firstOrNull { it.canReply } ?: chats.firstOrNull()
        if (chat == null) {
            if (!strict) return false
            feed += Note(nextId(), Tone.INFO, "I can't find a chat with $who", "Hapuya can reply to chats that sent you a notification recently. Open the Inbox to see them.", listOf(NoteAction.OPEN_INBOX), how = how)
            return true
        }
        replyPlan(chat, body, said, how)
        return true
    }

    private fun replyPlan(chat: com.hapuya.android.data.Message, body: String, said: String, how: How) {
        val plan = Plan(Kind.REPLY, body.replaceFirstChar { it.uppercase() }, command = said, to = chat.conversation, app = chat.app, pkg = chat.pkg, key = chat.key)
        val card = PlanCard(nextId(), plan, how)
        feed += card
        // PRD F8: send without the Confirm tap only where the user turned on auto-send for this contact.
        if ("${chat.pkg}|${chat.conversation}" in g.store.rules.value.autoSend) confirm(card.id)
    }

    // --- other apps: calls, messages, email, maps, music, settings ---

    private fun known(): List<String> = g.store.rules.value.people.flatMap { (k, v) -> listOf(k, v.substringBefore('|')) } +
        g.store.messages.value.map { it.conversation }

    /** "Call Mum", "WhatsApp Tobi I'm on my way", "Navigate to the airport"… True if handled. */
    private fun actionCommand(said: String): Boolean {
        val a = runCatching { Actions.parse(said, known()) }.getOrNull() ?: return false
        val how = How("On-phone rules", 0)
        when (a) {
            is AppAction.Call -> withContact(a.who, email = false, how) { name, number ->
                feed += PlanCard(nextId(), Plan(Kind.CALL, name, command = said, to = name, target = number, action = a), how)
            }
            is AppAction.Message -> {
                // A chat that wrote recently can be answered right here, through its own reply button.
                val chat = if (a.body.isNotEmpty() && g.phone.hasNotificationAccess()) chatFor(a.who, a.via) else null
                if (chat != null) { replyPlan(chat, a.body, said, how); return true }
                val via = if (a.via == Via.ANY) Via.SMS else a.via
                val app = if (via == Via.SMS) "Messages" else via.label
                if (via == Via.TELEGRAM) {
                    feed += PlanCard(nextId(), Plan(Kind.MESSAGE, a.body, command = said, to = a.who, app = app, action = a.copy(via = via)), how)
                } else withContact(a.who, email = false, how) { name, number ->
                    feed += PlanCard(nextId(), Plan(Kind.MESSAGE, a.body, command = said, to = name, app = app, target = number, action = a.copy(via = via)), how)
                }
            }
            is AppAction.Email -> withContact(a.who, email = true, how) { name, address ->
                val title = a.subject.ifBlank { a.body }.ifBlank { "Email to $name" }
                feed += PlanCard(nextId(), Plan(Kind.EMAIL, title, command = said, to = name, app = "Email", target = address, action = a), how)
            }
            is AppAction.OpenApp -> {
                val app = g.phone.findApp(a.name)
                if (app == null) {
                    feed += Note(nextId(), Tone.INFO, com.hapuya.android.core.t("I can't find %s").replace("%s", a.name), com.hapuya.android.core.t("No app called “%s” is installed. Check the name, or install it from Google Play.").replace("%s", a.name), how = how)
                    return true
                }
                doNow(Plan(Kind.OPEN, app.label, command = said, app = app.label, pkg = app.pkg, action = a), how)
            }
            else -> doNow(Plan(Kind.OPEN, label(a), command = said, action = a), how)
        }
        return true
    }

    /** Opening an app, a map or a search changes nothing, so it happens at once; the card is the receipt. */
    private fun doNow(p: Plan, how: How) {
        val card = PlanCard(nextId(), p, how)
        feed += card
        confirm(card.id)
    }

    private fun label(a: AppAction): String = when (a) {
        is AppAction.Navigate -> if (a.nearby) "${a.place.replaceFirstChar { it.uppercase() }} near you" else a.place.replaceFirstChar { it.uppercase() }
        is AppAction.Search -> a.query
        is AppAction.Play -> a.query.replaceFirstChar { it.uppercase() } + if (a.app.isNotEmpty()) " · ${a.app}" else ""
        is AppAction.Torch -> if (a.on) "Torch on" else "Torch off"
        is AppAction.Camera -> if (a.video) "Video camera" else if (a.selfie) "Selfie camera" else "Camera"
        is AppAction.OpenSetting -> "${a.setting.label} settings"
        is AppAction.Volume -> if (a.change > 0) "Volume up" else "Volume down"
        else -> ""
    }

    private fun chatFor(who: String, via: Via): com.hapuya.android.data.Message? {
        val pkgs = when (via) {
            Via.WHATSAPP -> listOf("com.whatsapp", "com.whatsapp.w4b")
            Via.TELEGRAM -> listOf("org.telegram.messenger")
            Via.SMS -> listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms")
            else -> null
        }
        val alias = g.store.rules.value.people[who.lowercase()]?.substringBefore('|')
        val chats = g.store.messages.value.filter { m ->
            m.canReply && (pkgs == null || m.pkg in pkgs) &&
                (m.conversation.equals(who, true) || (alias != null && m.conversation.equals(alias, true)) || m.conversation.startsWith("$who ", true))
        }
        return chats.maxByOrNull { it.time }
    }

    /**
     * Finds the number (or email address) for who the user named: typed in the command, remembered
     * from an earlier pick, or chosen now with the Contact Picker (no contacts permission needed).
     */
    private fun withContact(who: String, email: Boolean, how: How, then: (name: String, value: String) -> Unit) {
        (if (email) Actions.emailAddress(who) else Actions.number(who))?.let { return then(who, it) }
        val saved = g.store.rules.value.people[(if (email) "email:" else "") + who.lowercase()]
        if (saved != null) return then(saved.substringBefore('|').ifBlank { who }, saved.substringAfter('|'))
        val pick = pickContact
        if (pick == null) {
            feed += Note(nextId(), Tone.INFO, com.hapuya.android.core.t("Who is %s?").replace("%s", who), com.hapuya.android.core.t("Pick them from your contacts. I'll remember them for next time."), how = how)
            return
        }
        val askId = nextId()
        feed += Note(askId, Tone.INFO, com.hapuya.android.core.t("Who is %s?").replace("%s", who), "Pick them from your contacts. I'll remember them for next time.", how = how)
        pick(email) { r ->
            feed.removeAll { it.id == askId }
            if (r == null || r.second.isBlank()) {
                feed += Note(nextId(), Tone.INFO, "No contact chosen", "Nothing was done. Say it again when you're ready.", how = how)
                return@pick
            }
            val key = (if (email) "email:" else "") + who.lowercase()
            g.store.setRules(g.store.rules.value.let { it.copy(people = it.people + (key to "${r.first}|${r.second}")) })
            then(if (r.first.equals(who, true)) who else "$who (${r.first})", r.second)
        }
    }

    /** Forget what the user calls someone. */
    fun forget(key: String) = g.store.setRules(g.store.rules.value.let { it.copy(people = it.people - key) })

    fun canCallDirectly() = g.phone.canCall()

    private fun inOtherApp(p: Plan): Done? {
        // The card's text may have been edited: send what the user last saw.
        val a = when (val x = p.action) {
            is AppAction.Message -> x.copy(body = p.title)
            is AppAction.Email -> if (x.subject.isNotBlank() || x.body.isBlank()) x.copy(subject = p.title) else x.copy(body = p.title)
            null -> return null
            else -> x
        }
        val did = runCatching { g.phone.perform(a, p.target) }.getOrNull() ?: return null
        return when (p.kind) {
            Kind.CALL -> Done(did, "${p.to} · ${p.target}", warning = if (did == "Ready to call") "Tap the call button to ring. Allow Hapuya to make calls and it dials straight away." else "")
            Kind.MESSAGE, Kind.EMAIL -> Done(
                did, "To ${p.to}" + (if (p.title.isNotBlank()) ": “${p.title}”" else ""),
                warning = com.hapuya.android.core.t("Check it and tap Send in %s. Hapuya never sends from another app by itself.").replace("%s", com.hapuya.android.core.t(p.app)), needsYou = true,
            )
            else -> Done(did, p.title)
        }
    }

    private fun sendReply(p: Plan): Done? {
        if (!g.phone.reply(p.key, p.title)) return null
        return Done("Sent", "To ${p.to} on ${p.app}: “${p.title}”")
    }

    /** Sends a reply typed or chosen in the Inbox. The Send tap there is the approval. */
    fun replyFromInbox(m: com.hapuya.android.data.Message, text: String, engine: String = "You"): Boolean {
        val ok = g.phone.reply(m.key, text)
        g.store.log(if (ok) "Sent" else "Failed", "To ${m.conversation} on ${m.app}: “$text”", "", engine)
        if (ok) g.store.markRead(m.pkg, m.conversation)
        return ok
    }

    private fun whenText(p: Plan): String = listOfNotNull(
        p.at?.let { Fmt.dateTime(it, today()) } ?: p.day?.let { Fmt.day(it, today()) + ", all day" },
        Fmt.repeats(p.rrule).takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    private fun remind(p: Plan): Done? {
        val at = p.at ?: return null
        val r = g.scheduler.add(p.title, at, p.rrule)
        // Verify: read it back from the store and from the phone's alarm list.
        if (g.store.reminder(r.id) == null || !g.scheduler.isScheduled(r.id)) {
            g.scheduler.delete(r.id)
            return null
        }
        val detail = "${p.title} · ${whenText(p)}"
        if (!g.phone.notificationsOn()) return Done(
            "Saved, but it can't alert you", detail, Undo.OfReminder(r.id), Open.Upcoming,
            "Notifications are off for Hapuya, so this reminder can't reach you. Turn them on and it will.",
            needsYou = true, fix = NoteAction.NOTIFICATION_SETTINGS,
        )
        val warning = if (!g.scheduler.exact()) "Your phone may deliver this a few minutes late." else ""
        return Done("Reminder set", detail, Undo.OfReminder(r.id), Open.Upcoming, warning)
    }

    private fun timer(p: Plan): Done? {
        val mins = p.minutes ?: return null
        return if (g.phone.setTimer(secondsOf(mins), p.title)) Done("Timer started", "${Fmt.length(mins)} · ${p.title}", open = Open.Timers) else null
    }

    private fun alarm(p: Plan): Done? {
        val at = p.at ?: return null
        // The Clock app only takes an hour and minute (the next time it comes round).
        if (p.rrule.isBlank() && Duration.between(g.brain.now(), at).toHours() >= 24) {
            val r = g.scheduler.add(p.title, at, "")
            return Done(
                "Reminder set instead of an alarm", "${p.title} · ${whenText(p)}", Undo.OfReminder(r.id), Open.Upcoming,
                "The Clock app only accepts alarms for the next 24 hours, so Hapuya will alert you itself.",
            )
        }
        return if (g.phone.setAlarm(at, p.title, p.rrule)) Done("Alarm set", "${p.title} · ${whenText(p)}", open = Open.Alarms) else null
    }

    private fun event(p: Plan): Done? {
        val id = runCatching { g.phone.insertEvent(p) }.getOrNull() ?: return draftEvent(p)
        // Verify: the event must be readable back from the calendar.
        if (!runCatching { g.phone.eventExists(id) }.getOrDefault(false)) return null
        return Done("Added to your calendar", "${p.title} · ${whenText(p)}", Undo.OfEvent(id), Open.Event(id))
    }

    private fun draftEvent(p: Plan): Done? =
        if (g.phone.openCalendarDraft(p)) Done(
            "Waiting for you in Calendar", "${p.title} · ${whenText(p)}",
            warning = "Tap Save in your calendar to finish. Allow calendar access and Hapuya adds events by itself.", needsYou = true,
        )
        else null

    fun undo(planId: Long) {
        val c = find<PlanCard>(planId) ?: return
        when (val u = c.done?.undo) {
            is Undo.OfReminder -> g.scheduler.delete(u.id)
            is Undo.OfEvent -> g.phone.deleteEvent(u.id)
            null -> return
        }
        g.store.log("Undone", c.done.detail, c.plan.command, c.how.engine)
        replace(planId, c.copy(status = Status.UNDONE))
    }

    // --- lists and deletes ---

    private fun list(r: Reply.ShowList) {
        val now = g.brain.now()
        when (r.what) {
            ListOf.REMINDERS -> {
                val rows = g.store.reminders.value.filter { !it.done && (r.day == null || it.at.toLocal().toLocalDate() == r.day) }
                    .map { Row(it.title, listOf(Fmt.dateTime(it.at.toLocal(), now.toLocalDate()), Fmt.repeats(it.rrule)).filter(String::isNotBlank).joinToString(" · ")) }
                val whenLabel = r.day?.let { Fmt.day(it, now.toLocalDate()).lowercase() }
                feed += ListCard(
                    nextId(), if (whenLabel != null) "Reminders $whenLabel" else "Your reminders", rows,
                    if (whenLabel != null) "No reminders $whenLabel." else "You have no reminders yet.", Open.Upcoming,
                )
            }
            ListOf.EVENTS -> {
                val day = r.day ?: now.toLocalDate()
                fun show() {
                    val rows = runCatching { g.phone.events(day) }.getOrDefault(emptyList())
                        .map { Row(it.title, if (it.allDay) "All day" else "${Fmt.time(it.begin.toLocalTime())} – ${Fmt.time(it.end.toLocalTime())}") }
                    val label = Fmt.day(day, now.toLocalDate())
                    feed += ListCard(nextId(), "Calendar · $label", rows, "Nothing in your calendar ${label.lowercase().let { if (it == "today" || it == "tomorrow") it else "on $it" }}.")
                }
                if (g.phone.hasCalendarAccess()) show()
                else requestCalendar?.invoke { granted ->
                    if (granted) show()
                    else feed += Note(nextId(), Tone.INFO, "I need calendar access for that", "Allow calendar access and ask again. Hapuya only reads the day you ask about.")
                } ?: run { feed += Note(nextId(), Tone.INFO, "I need calendar access for that", "Allow calendar access and ask again.") }
            }
        }
    }

    private fun delete(r: Reply.DeleteReminder) {
        val active = g.store.reminders.value.filter { !it.done }
        val byTime = r.at?.let { at -> active.filter { it.at.toLocal() == at } }.orEmpty()
        val byTitle = r.title.takeIf { it.isNotBlank() }?.let { t -> active.filter { it.title.contains(t, ignoreCase = true) } }.orEmpty()
        val hits = (if (byTime.isNotEmpty()) byTime else byTitle)
        when (hits.size) {
            1 -> feed += DeleteCard(nextId(), hits.first())
            0 -> feed += Note(nextId(), Tone.INFO, "I couldn't find that reminder", "Open Upcoming to see all your reminders.", listOf(NoteAction.OPEN_UPCOMING))
            else -> feed += Note(nextId(), Tone.INFO, "More than one reminder matches", "Open Upcoming and delete the one you mean.", listOf(NoteAction.OPEN_UPCOMING))
        }
    }

    fun confirmDelete(id: Long) {
        val c = find<DeleteCard>(id) ?: return
        if (c.status != Status.PENDING) return
        g.scheduler.delete(c.reminder.id)
        g.store.log("Reminder deleted", c.reminder.title, "", "On-phone rules")
        replace(id, c.copy(status = Status.DONE))
    }

    fun cancelDelete(id: Long) {
        val c = find<DeleteCard>(id) ?: return
        if (c.status == Status.PENDING) replace(id, c.copy(status = Status.CANCELLED))
    }

    // --- notes ---

    fun act(noteId: Long, action: NoteAction) {
        val n = find<Note>(noteId)
        when (action) {
            NoteAction.REMIND_INSTEAD -> n?.command?.takeIf { it.isNotBlank() }?.let { submit("Remind me to " + it.replaceFirstChar { c -> c.lowercase() }) }
            NoteAction.ASK_AI_APP -> n?.command?.takeIf { it.isNotBlank() }?.let { waitingForApp = it; navigate?.invoke(action) }
            else -> navigate?.invoke(action)
        }
    }

    /** Text shared back from an AI app. It is data: it can only become a plan the user still has to confirm. */
    fun sharedBack(text: String) {
        val cmd = waitingForApp ?: run {
            feed += Note(nextId(), Tone.INFO, "Nothing to match that to", "Share an AI app's answer only after you tap “Ask an AI app” on a command.")
            return
        }
        waitingForApp = null
        val reply = g.brain.fromShared(text, cmd)
        if (reply == null) feed += Note(nextId(), Tone.PROBLEM, "I couldn't use that answer", "The AI app's reply wasn't in the form Hapuya expects. Try rephrasing your command.")
        else show(Understood(reply, "AI app", 0, text.take(200)), cmd)
    }

    fun cancelWaiting() { waitingForApp = null }

    fun clear() { feed.clear(); waitingForApp = null }

    companion object {
        private val REPLY = Regex("""^\s*(?:please\s+)?(?:reply|text|message|answer|send a (?:message|text))\s+(?:to\s+)?(.+?)\s*(?::|,|\s+that\s+|\s+saying\s+|\s+say\s+|\s+-\s+)\s*(.+)$""", RegexOption.IGNORE_CASE)
    }
}
