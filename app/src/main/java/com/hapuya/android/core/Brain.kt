package com.hapuya.android.core

import com.hapuya.tools.intenteval.CrossCheck
import com.hapuya.tools.intenteval.Intent
import com.hapuya.tools.intenteval.Mode
import com.hapuya.tools.intenteval.Resolver
import com.hapuya.tools.intenteval.Titles
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** How well a connected AI understood the quality check (PRD F13). */
enum class Quality(val label: String) { FULL("Full"), BASIC("Basic"), NOT_USABLE("Not usable") }

/** REPLY sends through a chat's own reply button; CALL, MESSAGE, EMAIL and OPEN act in other apps. */
enum class Kind { REMINDER, EVENT, ALARM, TIMER, REPLY, CALL, MESSAGE, EMAIL, OPEN }

/** What Hapuya is about to do, shown to the user before anything happens. */
data class Plan(
    val kind: Kind,
    val title: String,
    /** A date and time; null for timers and all-day events. */
    val at: LocalDateTime? = null,
    /** An all-day event's date. */
    val day: LocalDate? = null,
    /** RRULE without the prefix, or "". */
    val rrule: String = "",
    /** Event length or timer length, in minutes. */
    val minutes: Double? = null,
    val command: String = "",
    /** Replies: who to, through which app, and the chat's notification key. */
    val to: String = "",
    val app: String = "",
    val pkg: String = "",
    val key: String = "",
    /** Calls and messages: the phone number or email address. */
    val target: String = "",
    /** CALL, MESSAGE, EMAIL and OPEN: what to do in the other app. */
    val action: AppAction? = null,
)

/** A quick answer to a question: either a rewritten command, or "open the pickers". */
data class Option(val label: String, val command: String? = null, val pick: Boolean = false)

enum class Why { MONEY, COMMERCE, NOT_YET, CLOCK_APP, UNKNOWN }
enum class ListOf { REMINDERS, EVENTS }

sealed interface Reply {
    /** Understood; waits for the user's Confirm. */
    data class Confirm(val plan: Plan) : Reply
    /** One thing is missing or unclear. [draft] is what is known so far. */
    data class Ask(val question: String, val options: List<Option>, val command: String, val draft: Plan?) : Reply
    /** Something Hapuya won't or can't do. */
    data class Refused(val why: Why) : Reply
    data class ShowList(val what: ListOf, val day: LocalDate?) : Reply
    data class DeleteReminder(val at: LocalDateTime?, val title: String) : Reply
}

/** How a reply was reached: shown under "How I understood this". */
data class Understood(val reply: Reply, val engine: String, val ms: Long, val aiSaid: String = "", val note: String = "")

/** An optional AI. Only ever asked to label a command; code decides everything else. */
interface AiAsk {
    /** The name of the AI that would answer, or null if none is connected. */
    suspend fun available(): String?
    suspend fun ask(system: String, user: String): String
    /** False when the quality check found this AI not usable: the rules then work alone. */
    fun usable(name: String): Boolean = true
}

/**
 * Understands one command. The rules answer first, on the phone, in milliseconds.
 * An AI is asked only when the rules can't place the command, and its answer goes
 * through the same word check and date rules, so it can never approve an action.
 */
class Brain(private val ai: AiAsk?, private val clock: () -> LocalDateTime = { LocalDateTime.now().withSecond(0).withNano(0) }) {
    private val mode = Mode.SHORT_COMPACT

    fun now(): LocalDateTime = clock()

    fun rules(cmd: String): Intent = Resolver.resolve(CrossCheck.fromWords(cmd), now())

    /** The rules' answer when no AI could help (most commands, a few ms); null when an AI might. */
    fun quick(command: String): Understood? {
        val cmd = command.trim().replace(Regex("\\s+"), " ")
        val t0 = System.nanoTime()
        if (foreign(cmd)) return null
        val byRules = rules(cmd)
        if (mightNeedAi(byRules)) return null
        return Understood(toReply(byRules, cmd), "On-phone rules", (System.nanoTime() - t0) / 1_000_000)
    }

    suspend fun understand(command: String, onThinking: (String) -> Unit = {}): Understood {
        val cmd = command.trim().replace(Regex("\\s+"), " ")
        val t0 = System.nanoTime()
        fun ms() = (System.nanoTime() - t0) / 1_000_000
        val byRules = rules(cmd)
        val foreign = foreign(cmd)
        if (!foreign && !mightNeedAi(byRules)) return Understood(toReply(byRules, cmd), "On-phone rules", ms())
        val name = runCatching { ai?.available() }.getOrNull()
            ?: return Understood(toReply(byRules, cmd), "On-phone rules", ms())
        if (ai?.usable(name) == false) return Understood(toReply(byRules, cmd), "On-phone rules", ms(), note = "$name didn't pass the quality check, so the rules were used.")
        onThinking(name)
        val raw = runCatching { ai!!.ask(mode.systemPrompt(), mode.userMessage(cmd)) }.getOrElse {
            return Understood(toReply(byRules, cmd), "On-phone rules", ms(), note = "$name didn't answer (${it.message ?: it.javaClass.simpleName}), so the rules were used.")
        }
        val byAi = runCatching { mode.decode(raw, cmd, now()) }.getOrNull()
            ?: return Understood(toReply(byRules, cmd), "On-phone rules", ms(), raw, "$name's answer wasn't usable, so the rules were used.")
        // Titles.fromWords reads English; for another language keep the AI's own title.
        val title = (if (foreign) "" else Titles.fromWords(cmd, byAi.intent)).ifBlank { byAi.title.replaceFirstChar { it.uppercase() } }
        return Understood(toReply(byAi.copy(title = title), cmd), name, ms(), raw)
    }

    /**
     * PRD F13 quality check, run after set-up: five everyday commands the rules already answer,
     * put to the AI the way real commands are. Each counts when the AI reaches the same action
     * and time as the rules. 5 or 4 = Full, 3 or 2 = Basic, fewer = Not usable (the rules carry on alone).
     */
    suspend fun qualityCheck(): Quality {
        val a = ai ?: return Quality.NOT_USABLE
        val probes = listOf(
            "Remind me tomorrow at 9 to call Mum",
            "Add lunch with Tobi on Friday at 1pm",
            "Set an alarm for 6:30am",
            "Remind me every Monday at 8am to plan the week",
            "Set a timer for 12 minutes",
        )
        var score = 0
        for (p in probes) {
            val expected = rules(p)
            val raw = runCatching { a.ask(mode.systemPrompt(), mode.userMessage(p)) }.getOrNull() ?: continue
            val got = runCatching { mode.decode(raw, p, now()) }.getOrNull() ?: continue
            if (got.intent == expected.intent && got.whenLocal == expected.whenLocal) score++
        }
        return when { score >= 4 -> Quality.FULL; score >= 2 -> Quality.BASIC; else -> Quality.NOT_USABLE }
    }

    /** The text handed to an AI app (ChatGPT, Gemini…) when the user asks one for help. */
    fun appPrompt(cmd: String): String = mode.systemPrompt() + "\n\n" + mode.userMessage(cmd) + "\n\nReply with the one line only."

    /** An AI app's answer, shared back by the user. Null if it isn't in the expected form. */
    fun fromShared(raw: String, cmd: String): Reply? {
        val i = runCatching { mode.decode(raw, cmd, now()) }.getOrNull() ?: return null
        val title = Titles.fromWords(cmd, i.intent).ifBlank { i.title.replaceFirstChar { it.uppercase() } }
        return toReply(i.copy(title = title), cmd)
    }

    /** A command in another language: Hapuya's own rules read English, so it goes to the AI. */
    private fun foreign(cmd: String): Boolean = !I18n.english && !ENGLISH.containsMatchIn(cmd)

    private val ENGLISH = Regex("""\b(remind|alarm|timer|set|add|schedule|meeting|tomorrow|today|tonight|reply|delete|cancel|what's|show|wake)\b""", RegexOption.IGNORE_CASE)

    /** The rules couldn't place it, and the words suggest there is something an AI could read. */
    private fun mightNeedAi(i: Intent): Boolean = when {
        i.intent == "other" -> true
        i.expect == "clarify:invalid-time" -> true
        i.expect == "clarify:when" && i.intent.endsWith(".create") -> TIME_HINT.containsMatchIn(i.title)
        else -> false
    }

    fun toReply(i: Intent, cmd: String): Reply {
        val expect = i.expect
        val kind = when (i.intent) {
            "reminder.create" -> Kind.REMINDER
            "event.create" -> Kind.EVENT
            "alarm.set" -> Kind.ALARM
            "timer.set" -> Kind.TIMER
            else -> null
        }
        val at = runCatching { LocalDateTime.parse(i.whenLocal) }.getOrNull()
        val day = runCatching { LocalDate.parse(i.whenLocal) }.getOrNull()
        val minutes = i.durationMin.toDoubleOrNull()
        val draft = kind?.let { Plan(it, i.title.ifBlank { defaultTitle(it) }, at, day, i.recurrence, minutes, cmd) }
        return when {
            i.intent == "payment" || expect == "block:money" -> Reply.Refused(Why.MONEY)
            i.intent == "booking" || expect.startsWith("unsupported:commerce") -> Reply.Refused(Why.COMMERCE)
            i.intent == "alarm.update" || expect.startsWith("unsupported:clock-app") -> Reply.Refused(Why.CLOCK_APP)
            i.intent == "reminder.list" -> Reply.ShowList(ListOf.REMINDERS, day ?: at?.toLocalDate())
            i.intent == "event.list" -> Reply.ShowList(ListOf.EVENTS, day ?: at?.toLocalDate())
            i.intent == "reminder.delete" -> Reply.DeleteReminder(at, i.title)
            i.intent == "other" -> Reply.Refused(Why.UNKNOWN)
            draft == null -> Reply.Refused(Why.NOT_YET)
            expect.startsWith("unsupported:location") -> {
                val without = cmd.replace(PLACE_CLAUSE, " ").replace(Regex("\\s+"), " ").trim()
                if (without == cmd || PLACE_CLAUSE.containsMatchIn(without)) Reply.Refused(Why.NOT_YET)
                else Reply.Ask("I can't remind you by place yet. What time should I remind you instead?", whenOptions(without, draft.kind), without, draft)
            }
            expect.startsWith("unsupported") -> Reply.Refused(Why.NOT_YET)
            expect.startsWith("clarify:") -> ask(expect.removePrefix("clarify:"), cmd, draft)
            draft.kind == Kind.TIMER -> if (minutes != null && minutes > 0) Reply.Confirm(draft) else Reply.Ask(
                "How long should the timer run?",
                listOf(5, 10, 15, 30).map { Option("$it min", "$cmd for $it minutes") }, cmd, draft,
            )
            draft.kind == Kind.EVENT && (at != null || day != null) -> Reply.Confirm(draft)
            at != null -> Reply.Confirm(draft)
            else -> ask("when", cmd, draft)
        }
    }

    private fun defaultTitle(k: Kind) = when (k) { Kind.ALARM -> "Alarm"; Kind.TIMER -> "Timer"; Kind.EVENT -> "Event"; Kind.REMINDER -> "Reminder"; else -> "" }

    private fun ask(what: String, cmd: String, draft: Plan): Reply.Ask {
        val today = now().toLocalDate()
        return when (what) {
            "time" -> {
                // "at 8" when 8 am has passed: this evening, or tomorrow morning?
                val m = BARE_AT.find(cmd)
                val opts = buildList {
                    if (m != null) {
                        val hm = m.groupValues[2]
                        val h = hm.substringBefore(':').substringBefore('.').toIntOrNull() ?: 0
                        if (h in 1..11 && LocalDateTime.of(today, java.time.LocalTime.of(h + 12, 0)) > now())
                            add(Option("Today, $hm pm", cmd.replaceRange(m.range, "at ${hm}pm")))
                        if (h in 1..12 && !cmd.contains("tomorrow", true))
                            add(Option("Tomorrow, $hm am", cmd.replaceRange(m.range, "tomorrow at ${hm}am")))
                    }
                    add(Option("Pick a time", pick = true))
                }
                Reply.Ask(if (m != null) "Is that morning or evening?" else "What time?", opts, cmd, draft)
            }
            "past-time" -> Reply.Ask(
                "That time has already passed. When instead?",
                buildList {
                    if (!cmd.contains("yesterday", true)) {
                        val moved = if (TODAY.containsMatchIn(cmd)) cmd.replace(TODAY, "tomorrow") else "$cmd tomorrow"
                        add(Option("Same time tomorrow", moved))
                    }
                    add(Option("Pick date & time", pick = true))
                }, cmd, draft,
            )
            "which-day" -> {
                val m = NEXT_DAY.find(cmd)
                val dow = m?.let { DAYS[it.groupValues[1].lowercase().take(3)] }
                val opts = buildList {
                    if (m != null && dow != null) {
                        val first = today.with(TemporalAdjusters.next(dow))
                        for (d in listOf(first, first.plusWeeks(1))) {
                            add(Option(d.format(DAY_LABEL), cmd.replaceRange(m.range, "on " + d.format(MONTH_DAY))))
                        }
                    }
                    add(Option("Pick a date", pick = true))
                }
                Reply.Ask("Which ${dow?.let { it.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) } ?: "day"} do you mean?", opts, cmd, draft)
            }
            "which-date", "invalid-date" -> Reply.Ask("Which date do you mean?", listOf(Option("Pick a date", pick = true)), cmd, draft)
            "invalid-time" -> Reply.Ask("I couldn't read that time. When should it be?", whenOptions(cmd, draft.kind), cmd, draft)
            else -> Reply.Ask(
                when (draft.kind) {
                    Kind.ALARM -> "What time should the alarm ring?"
                    Kind.EVENT -> "When is it?"
                    else -> "When should I remind you?"
                },
                whenOptions(cmd, draft.kind), cmd, draft,
            )
        }
    }

    private fun whenOptions(cmd: String, kind: Kind): List<Option> = buildList {
        if (kind != Kind.ALARM) {
            add(Option("In 1 hour", "$cmd in 1 hour"))
            if (now().hour < 17) add(Option("This evening", "$cmd this evening"))
            add(Option("Tomorrow morning", "$cmd tomorrow morning"))
        }
        add(Option(if (kind == Kind.ALARM) "Pick a time" else "Pick date & time", pick = true))
    }

    /** The user typed an answer to a question instead of tapping a chip. */
    fun combine(question: Reply.Ask, answer: String): String {
        val a = answer.trim()
        return if (NEW_COMMAND.containsMatchIn(a)) a else "${question.command} $a"
    }

    companion object {
        private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
        private val TIME_HINT = rx("""\b(after|before|once|until|till|by|at|on|in|next|this|around|when|while|during|every|each)\b|\d""")
        private val BARE_AT = rx("""\b(at|by|around|about)\s+(\d{1,2}(?:[:.]\d{2})?)\b(?!\s*[ap]\.?m)""")
        private val TODAY = rx("""\b(today|this (morning|afternoon|evening)|tonight)\b""")
        private val NEXT_DAY = rx("""\bnext\s+((?:mon|tues?|wed(?:nes)?|thu(?:rs?)?|fri|sat(?:ur)?|sun)(?:day)?)\b""")
        private val PLACE_CLAUSE = rx("""\s*,?\s*\bwhen (i|we)(['’]m| am|['’]re| are)? .*?(?=\s+to\b|$)""")
        private val NEW_COMMAND = rx("""^\s*(remind me|set (an?|the) |add |schedule |create |put |block |wake me|start a|what|show|delete|cancel)""")
        private val DAYS = mapOf(
            "mon" to DayOfWeek.MONDAY, "tue" to DayOfWeek.TUESDAY, "wed" to DayOfWeek.WEDNESDAY, "thu" to DayOfWeek.THURSDAY,
            "fri" to DayOfWeek.FRIDAY, "sat" to DayOfWeek.SATURDAY, "sun" to DayOfWeek.SUNDAY,
        )
        private val DAY_LABEL = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
        private val MONTH_DAY = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH)
    }
}
