package com.hapuya.tools.intenteval

/**
 * Builds a short title from the user's own words: "Remind me tomorrow at 9 to call
 * Mum" -> "Call Mum". Used by the rules engine (no model) and as the title whenever
 * a model's title is missing. Only time words and command words are removed; the
 * task itself is kept as the user said it.
 */
object Titles {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private const val DAY = """(mon|tues?|wed(nes)?|thu(rs?)?|fri|sat(ur)?|sun)(day)?s?"""
    private const val PART = """(morning|afternoon|evening|night)"""
    private const val NUM = """(\d+|a couple of|a few|an|a|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty-five|forty|sixty|half an?)"""
    private const val UNIT = """(minute|min|hour|hr|day|week|fortnight|month|year)s?"""
    private const val MONTH = """(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sept?|oct|nov|dec)\.?"""
    private const val ORD = """\d{1,2}(st|nd|rd|th)?"""
    private const val CLOCK = """\d{1,2}([:.]\d{2})?(\s*[ap]\.?m\.?)?"""
    private const val HOLIDAY = """(christmas( eve| day)?|xmas( eve)?|new year['’]?s?( eve| day)?|thanksgiving|halloween|valentine['’]?s?( day)?|independence day)"""

    /** One time phrase. Tried at the end of the text (and at the start) until nothing more comes off. */
    private val TIME = listOf(
        """the day after tomorrow""",
        """(early |late |later |first thing )?(today|tonight|tomorrow|yesterday)( $PART)?( or the day after)?""",
        """(early |late |later |first thing )?(this|in the|every|each) $PART""",
        """(on |for |this |next |every |each |next week |every other )?$DAY( and $DAY)*( $PART)?""",
        """(every|each) (weekday|weekend)s?( $PART)?""",
        """(at |around |about |by |for )?$CLOCK""",
        """(at |around |about |by )?(noon|midday|midnight|lunchtime|(the )?end of (the )?day|eod)""",
        // "lunch" is a time only after at/by/around ("at lunch"); "lunch with Tobi" is the task.
        """(at |around |about |by |over |before |after )lunch""",
        """(at |around )?(half|quarter) (past|to) \w+""",
        """(at |around )?half \w+""",
        """\d{1,2} o['’]?clock""",
        """in $NUM( and a half)? $UNIT( and a half)?( and \d+ (minute|min)s?)?""",
        """in half an hour|in a fortnight""",
        """$NUM $UNIT from now""",
        """(a|one|two|\d+) weeks? from $DAY""",
        """(on |for )?(the )?$ORD( of)? $MONTH""",
        """(on |for )?$MONTH $ORD""",
        """(on |for )?\d{1,2}/\d{1,2}(/\d{4})?""",
        """(on |for )?the $ORD( of (every|each|the) month)?""",
        """(on |for )?the last day of (every|each|the) month""",
        """(on |for )?$HOLIDAY( $PART)?""",
        """(every|each)( other)?( $NUM)? $UNIT""",
        """(every|each) (year|month|week|day|hour)""",
        """daily|nightly|hourly|weekly|monthly|yearly|annually""",
        """from $CLOCK (to|until|till|-) ?$CLOCK""",
        """for $NUM( and a half)? (minute|min|hour|hr)s?( and \d+ (minute|min)s?)?""",
        """(sometime|some time|soon|later|at some point|one day)( this week| next week)?""",
        """this week|next week|this weekend""",
        """(in|on|to) (my|the) calendar""",
        """as an? (yearly |annual |weekly |monthly )?(all[- ]day )?event""",
        """all[- ]day""",
        """please""",
    ).map { it }

    private val TAIL = rx("""[\s,]+(""" + TIME.joinToString("|") { "(?:$it)" } + """)\s*$""")
    private val HEAD = rx("""^\s*(""" + TIME.joinToString("|") { "(?:$it)" } + """)[\s,]+""")
    private val ONLY = rx("""^\s*(""" + TIME.joinToString("|") { "(?:$it)" } + """)\s*$""")

    private fun stripTail(s: String): String {
        var t = s.trim().trimEnd('.', '!', '?', ',')
        repeat(10) {
            val n = t.replace(TAIL, "").trim().trimEnd(',')
            if (n == t) return t
            t = n
        }
        return t
    }

    private fun stripHead(s: String): String {
        var t = s.trim()
        repeat(10) {
            val n = t.replace(HEAD, "").trim()
            if (n == t) return t
            t = n
        }
        return t
    }

    private fun isOnlyTime(s: String): Boolean {
        val t = stripHead(s)
        return t.isBlank() || ONLY.matches(t)
    }

    private fun tidy(s: String): String {
        var t = stripTail(stripHead(s))
        if (ONLY.matches(t)) t = ""
        t = t.replace(rx("""^(to|about|that|for)\s+"""), "").replace(rx("""^(an?|the)\s+"""), "").trim().trim('"', '“', '”', '\'')
        return t.replaceFirstChar { it.uppercase() }
    }

    private val NAMED = rx("""\b(?:called|named|labell?ed|titled)\s+(.+)$""")
    private val REMIND = rx("""^(?:.*?\b)?(?:remind me|set (?:up )?a reminder|add a reminder|create a reminder|make a reminder|reminder\s*:?|don['’]?t let me forget|i need to remember|remember)\b[\s,:]*(.*)$""")
    private val EVENT_VERB = rx("""^\s*(?:please\s+)?(?:add|schedule|put|block(?: out)?|create|set up|book|plan|arrange)\s+""")

    fun fromWords(said: String, intent: String): String {
        val w = said.trim().trimEnd('.', '!', '?')
        return when {
            intent == "timer.set" -> named(w) ?: rx("""\btimer for (?:the |my )?(?!\d|an? |one |two |three |four |five |six |seven |eight |nine |ten |half )(.+)$""").find(w)?.let { tidy(it.groupValues[1]) }
                ?.takeIf { it.isNotBlank() }
                ?: rx("""\b(?:an?|the|my)\s+([a-z][a-z' -]*?)\s+timer\b""").find(w)?.groupValues?.get(1)
                    ?.takeIf { !it.matches(rx("""new|quick|\d.*|.*(minute|min|hour|second|sec)s?""")) }?.replaceFirstChar { it.uppercase() }
                ?: "Timer"
            intent.startsWith("alarm") -> named(w)
                ?: rx("""\b(?:an?|the|my)\s+([a-z][a-z' -]*?)\s+alarm\b""").find(w)?.groupValues?.get(1)?.takeIf { !it.matches(rx("""new|quick|repeating|daily|weekly""")) }?.replaceFirstChar { it.uppercase() }
                ?: "Alarm"
            intent.endsWith(".list") || intent == "payment" || intent == "booking" || intent == "other" -> ""
            intent.endsWith(".snooze") -> ""
            // "Delete the meeting with Lisa tomorrow" -> "Meeting with Lisa"; "Delete my 3pm reminder" -> "".
            intent.endsWith(".delete") || intent.endsWith(".move") ->
                rx("""^\s*(?:delete|cancel|remove|clear|move|reschedule|push)\s+(?:the|my)\s+(.+)$""").find(w)?.groupValues?.get(1)
                    ?.replace(rx("""\s+to\s+.*$"""), "")?.let { stripTail(it) }
                    ?.takeIf { !it.matches(rx("""(\S+\s+)?(reminder|alarm|event|meeting|appointment)s?""")) }?.replaceFirstChar { it.uppercase() }.orEmpty()
            intent.endsWith(".update") -> rx("""\b(?:to|as)\s+(.+)$""").find(w)?.let { tidy(it.groupValues[1]) }.orEmpty()
            intent == "event.create" -> named(w) ?: event(w)
            else -> reminder(w)
        }
    }

    private fun named(w: String): String? = NAMED.find(w)?.let { tidy(it.groupValues[1]) }?.takeIf { it.isNotBlank() }

    private fun reminder(w: String): String {
        val rest = REMIND.find(w)?.groupValues?.get(1) ?: w
        // "tomorrow at 9 to call Mum": if everything before the first "to"/"about" is time words, the task follows it.
        rx("""^(.*?)\b(?:to|about|that)\s+(.+)$""").find(rest)?.let { m ->
            if (isOnlyTime(m.groupValues[1])) return tidy(m.groupValues[2])
        }
        // "after the school run to buy bread": a "when" clause first, then the task (found on the S22+, 18 Nov).
        rx("""^(?:after|before|once|when|while|as soon as|by the time)\b.+?\bto\s+(.+)$""").find(rest)?.let { return tidy(it.groupValues[1]) }
        return tidy(rest)
    }

    private fun event(w: String): String {
        var t = w.replace(EVENT_VERB, "")
        // "Block 30 minutes tomorrow at 4pm for email": the length comes first, the subject after "for".
        rx("""^$NUM( and a half)? (minute|min|hour|hr)s?\b(.*)$""").find(t)?.let { m ->
            val after = m.groupValues.last()
            t = rx("""\bfor\s+(?!\d)(.+)$""").find(after)?.groupValues?.get(1) ?: after
        }
        t = t.replace(rx("""^(an?|the|my)\s+"""), "")
            .replace(rx("""^\d+[- ](minute|min|hour|hr)\s+"""), "")
            .replace(rx("""^(weekly|daily|monthly|yearly|annual|recurring|all[- ]day)\s+"""), "")
            .replace(rx("""^(event|meeting|appointment)\s+(?:for|about)\s+"""), "")
        // Time words can sit in the middle: "the dentist in my calendar on Friday from 2 to 3pm".
        t = stripTail(t)
        t = t.replace(rx("""\s+(?:in|on|to) (?:my|the) calendar\b"""), "")
        return tidy(t)
    }
}
