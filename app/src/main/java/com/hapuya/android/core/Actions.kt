package com.hapuya.android.core

/** Which app a message goes through. ANY = the chat the person last wrote from, else SMS. */
enum class Via(val label: String) { ANY(""), SMS("SMS"), WHATSAPP("WhatsApp"), TELEGRAM("Telegram"), EMAIL("Email") }

enum class Setting(val label: String) { WIFI("Wi-Fi"), BLUETOOTH("Bluetooth"), VOLUME("Volume"), DND("Do Not Disturb"), DISPLAY("Display"), BATTERY("Battery"), LOCATION("Location"), DATA("Mobile data") }

/**
 * Things Hapuya does in other apps through Google-approved routes (intents and app links):
 * the app opens with everything filled in. No screen reading, no Accessibility Service.
 */
sealed interface AppAction {
    data class OpenApp(val name: String) : AppAction
    data class Call(val who: String) : AppAction
    data class Message(val who: String, val body: String, val via: Via) : AppAction
    data class Email(val who: String, val subject: String, val body: String) : AppAction
    data class Navigate(val place: String, val nearby: Boolean = false) : AppAction
    data class Search(val query: String) : AppAction
    data class Play(val query: String, val app: String = "") : AppAction
    data class Torch(val on: Boolean) : AppAction
    data class Camera(val video: Boolean, val selfie: Boolean = false) : AppAction
    data class OpenSetting(val setting: Setting) : AppAction
    data class Volume(val change: Int) : AppAction
}

/**
 * Reads app commands: "Call Mum", "WhatsApp Tobi I'm on my way", "Navigate to the airport",
 * "Open Spotify", "Turn on the torch". English, rule-based, on the phone. Returns null for
 * anything else, so reminders, alarms and events go on to the [Brain].
 */
object Actions {
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** Words that turn a message into a scheduled one: those go to the Brain as reminders. */
    private val WHEN = rx("""\b(tomorrow|tonight|later|next (week|month|mon|tue|wed|thu|fri|sat|sun)\w*|on (mon|tue|wed|thu|fri|sat|sun)\w*|in \d+ (min|minute|hour)s?|at \d{1,2}([:.]\d{2})?\s*([ap]\.?m\.?)?)\b""")
    private val POLITE = rx("""^\s*(?:(?:can|could|would|will) you\s+|please\s+|i (?:want|need) (?:you )?to\s+|go ahead and\s+)+""")
    private val TAIL = rx("""[\s,]*(?:please|for me|now|right now|thanks|thank you)[\s.!?]*$""")

    private val APP_NAMES = listOf("whatsapp business" to Via.WHATSAPP, "whatsapp" to Via.WHATSAPP, "telegram" to Via.TELEGRAM, "sms" to Via.SMS, "text message" to Via.SMS, "text" to Via.SMS, "imessage" to Via.SMS, "messages" to Via.SMS, "email" to Via.EMAIL, "e-mail" to Via.EMAIL, "mail" to Via.EMAIL)

    private val CALL = rx("""^(?:(?:call|ring|phone|dial)\b|give (.+?) a (?:call|ring)\b)\s*(.*?)$""")
    private val CALL_VIA = rx("""\s+(?:on|via|through|using)\s+(whatsapp|telegram|phone|mobile|cell)$""")

    // "whatsapp Tobi ...", "text Mum ...", "message Ada on WhatsApp saying ...", "send a whatsapp to Tobi ...", "tell Mum ..."
    private val MSG = rx("""^(?:send\s+(?:an?\s+)?(whatsapp|telegram|text|sms|message|msg)(?:\s+message)?\s+to|(whatsapp|telegram|text|sms|message|msg|tell|let)|reply\s+to)\s+(.+)$""")
    private val MSG_SEP = rx("""\s*(?::|,|\s+saying\s+|\s+say\s+|\s+that\s+|\s+and say\s+|\s+and tell (?:him|her|them)\s+|\s+-\s+|\s+know\s+(?:that\s+)?)\s*""")
    private val VIA_IN = rx("""\s+(?:on|via|through|using|by)\s+(whatsapp business|whatsapp|telegram|sms|text message|text|imessage|messages)\b""")

    private val EMAIL = rx("""^(?:send\s+(?:an?\s+)?)?(?:e-?mail|mail)\s+(?:to\s+)?(.+)$""")
    private val ABOUT = rx("""\s+(?:about|regarding|re:?)\s+""")

    private val NAV = rx("""^(?:navigate|drive|take me|directions|get directions|show (?:me )?(?:the )?(?:way|route|directions)|how (?:do|can) i get|route me|guide me|show me how to get)\s*(?:me\s+)?(?:to|for|towards)?\s+(.+)$""")
    private val NEARBY = rx("""^(?:find|show|search for|look for|where(?:'s| is| are)?(?: the)?(?: nearest| closest)?|nearest|closest)\s+(?:me\s+)?(?:an?\s+|the\s+|some\s+)?(?:nearest\s+|closest\s+)?(.+?)\s+(?:near me|nearby|around me|around here|close by|close to me)$""")
    private val NEAREST = rx("""^(?:where(?:'s| is)\s+the\s+|find\s+(?:the|a|an)\s+)?(?:nearest|closest)\s+(.+)$""")
    private val MAP = rx("""^(?:show|find|open)\s+(.+?)\s+on (?:the )?maps?$""")

    private val SEARCH = rx("""^(?:search(?: the web| google| online)?(?: for)?|google|look up|look for|find out|bing)\s+(.+)$""")
    private val PLAY = rx("""^(?:play|put on|listen to|start playing)\s+(.+?)(?:\s+(?:on|in|using|with)\s+(spotify|youtube music|yt music|youtube|apple music|audiomack|boomplay|deezer|soundcloud))?$""")
    private val TORCH = rx("""^(?:turn|switch|put)\s+(on|off)\s+(?:the\s+|my\s+)?(?:torch|flashlight|flash ?light|flash)$|^(?:turn|switch|put)\s+(?:the\s+|my\s+)?(?:torch|flashlight|flash ?light|flash)\s+(on|off)$|^(torch|flashlight)\s+(on|off)$""")
    private val CAMERA = rx("""^(?:take|snap|capture|shoot|record|film|open the camera (?:and|to) (?:take|record))\s+(?:a\s+|an\s+|my\s+)?(photo|picture|pic|selfie|video|clip)\b.*$|^open (?:the\s+)?(selfie\s+)?camera$""")
    private val SETTING = rx("""^(?:turn|switch|put)\s+(?:on|off)\s+(?:the\s+|my\s+)?(wi-?fi|bluetooth|do not disturb|dnd|location|gps|mobile data|data|battery saver|power saving)(?:\s+mode)?$|^(?:turn|switch|put)\s+(?:the\s+|my\s+)?(wi-?fi|bluetooth|do not disturb|dnd|location|gps|mobile data|data|battery saver|power saving)(?:\s+mode)?\s+(?:on|off)$|^(?:open\s+)?(wi-?fi|bluetooth|do not disturb|dnd|display|brightness|location|battery|sound|volume)\s+settings$|^(?:silence|mute) (?:my |the )?phone$|^(?:put (?:my |the )?phone (?:on|in) )?(silent|do not disturb)(?: mode)?$""")
    private val VOLUME = rx("""^(?:turn|put|crank)\s+(?:the\s+)?(?:volume|sound|it)\s+(up|down)$|^(?:turn|put)\s+(up|down)\s+(?:the\s+)?(?:volume|sound)$|^(?:volume|sound)\s+(up|down)$|^(louder|quieter|softer)$|^(?:make it|be) (louder|quieter|softer)$""")
    private val OPEN = rx("""^(?:open|launch|start|run|go to|show me|bring up|switch to)\s+(?:the\s+|my\s+)?(.+?)(?:\s+app)?$""")

    /** Things "open X" must leave to other parts of Hapuya, or that aren't app names. */
    private val NOT_AN_APP = rx("""^(?:upcoming|inbox|settings for hapuya|a timer|an alarm|the timer|reminders?|my reminders|my day|today|tomorrow)$""")

    /** "Tell me a joke", "let us know": not a message to someone. */
    private val SELF = setOf("me", "us", "myself", "ourselves", "everyone", "everybody", "all")

    fun parse(command: String, knownNames: Collection<String> = emptyList()): AppAction? {
        val c = command.trim().replace(Regex("\\s+"), " ").replace(POLITE, "").replace(TAIL, "").trim().trimEnd('.', '!', '?')
        if (c.isEmpty()) return null
        if (c.startsWith("remind", ignoreCase = true) || c.startsWith("set ", ignoreCase = true)) return null

        TORCH.matchEntire(c)?.let { m ->
            val v = m.groupValues.drop(1).firstOrNull { it.equals("on", true) || it.equals("off", true) } ?: return@let
            return AppAction.Torch(v.equals("on", true))
        }
        VOLUME.matchEntire(c)?.let { m ->
            val v = m.groupValues.drop(1).first { it.isNotEmpty() }.lowercase()
            return AppAction.Volume(if (v == "up" || v == "louder") 1 else -1)
        }
        SETTING.matchEntire(c)?.let { m ->
            val w = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.lowercase() ?: "dnd"
            return AppAction.OpenSetting(settingOf(if (c.contains("silen", true) || c.contains("mute", true)) "dnd" else w))
        }
        CAMERA.matchEntire(c)?.let { m ->
            val what = m.groupValues[1].lowercase()
            return AppAction.Camera(video = what == "video" || what == "clip", selfie = what == "selfie" || m.groupValues[2].isNotEmpty())
        }

        CALL.matchEntire(c)?.let { m ->
            var who = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
            val via = CALL_VIA.find(who)
            if (via != null) {
                who = who.removeRange(via.range).trim()
                val app = via.groupValues[1].lowercase()
                if (app == "whatsapp" || app == "telegram") return AppAction.Message(cleanWho(who), "", if (app == "whatsapp") Via.WHATSAPP else Via.TELEGRAM)
            }
            who = cleanWho(who)
            if (who.isEmpty() || WHEN.containsMatchIn(who)) return null
            return AppAction.Call(who)
        }

        EMAIL.matchEntire(c)?.let { m -> return email(m.groupValues[1]) }

        MSG.matchEntire(c)?.let { m -> message(m, knownNames)?.let { return it } }

        NAV.matchEntire(c)?.let { m -> return AppAction.Navigate(cleanPlace(m.groupValues[1])) }
        NEARBY.matchEntire(c)?.let { m -> return AppAction.Navigate(cleanPlace(m.groupValues[1]), nearby = true) }
        NEAREST.matchEntire(c)?.let { m -> return AppAction.Navigate(cleanPlace(m.groupValues[1]), nearby = true) }
        MAP.matchEntire(c)?.let { m -> return AppAction.Navigate(cleanPlace(m.groupValues[1])) }

        PLAY.matchEntire(c)?.let { m ->
            val q = m.groupValues[1].trim()
            if (q.isNotEmpty() && !q.equals("it", true)) return AppAction.Play(q.removePrefix("some ").trim(), appName(m.groupValues[2]))
        }
        SEARCH.matchEntire(c)?.let { m -> return AppAction.Search(m.groupValues[1].trim()) }

        OPEN.matchEntire(c)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.isEmpty() || NOT_AN_APP.matches(name) || name.split(' ').size > 4) return null
            if (name.equals("camera", true)) return AppAction.Camera(video = false)
            return AppAction.OpenApp(name)
        }
        return null
    }

    private fun message(m: MatchResult, knownNames: Collection<String>): AppAction? {
        val verb = (m.groupValues[1].ifEmpty { m.groupValues[2] }).lowercase()
        var rest = m.groupValues[3].trim()
        var via = when (verb) {
            "whatsapp" -> Via.WHATSAPP
            "telegram" -> Via.TELEGRAM
            "sms" -> Via.SMS
            else -> Via.ANY
        }
        if (verb == "let" && !rest.contains(" know", true)) return null
        VIA_IN.find(rest)?.let { v ->
            via = APP_NAMES.first { it.first.equals(v.groupValues[1], true) }.second
            rest = rest.removeRange(v.range).trim()
        }
        val who: String
        val body: String
        val sep = MSG_SEP.find(rest)
        if (sep != null && sep.range.first > 0) {
            who = rest.substring(0, sep.range.first)
            body = rest.substring(sep.range.last + 1)
        } else {
            // "text Mum I'm running late": the name is the longest known name at the start, else one word.
            val known = knownNames.filter { it.isNotBlank() && rest.startsWith("$it ", ignoreCase = true) }.maxByOrNull { it.length }
            val n = known?.length ?: rest.indexOf(' ').takeIf { it > 0 } ?: rest.length
            who = rest.substring(0, n)
            body = rest.substring(n)
        }
        val w = cleanWho(who)
        val b = body.trim().trim('"', '“', '”', '\'').trim()
        if (w.isEmpty() || w.lowercase() in SELF || w.substringBefore(' ').lowercase() in SELF) return null
        // A message for later is a reminder: leave it to the Brain.
        if (WHEN.containsMatchIn(w)) return null
        // "Text Mum tomorrow at 9 happy birthday": the time comes straight after the name.
        if (sep == null && WHEN.find(b)?.range?.first == 0) return null
        if (b.isEmpty() && via == Via.ANY) return null
        return AppAction.Message(w, b.replaceFirstChar { it.uppercase() }, via)
    }

    private fun email(rest0: String): AppAction? {
        var rest = rest0.trim()
        val sep = MSG_SEP.find(rest)
        var body = ""
        if (sep != null && sep.range.first > 0) { body = rest.substring(sep.range.last + 1).trim(); rest = rest.substring(0, sep.range.first) }
        var subject = ""
        ABOUT.find(rest)?.let { a -> subject = rest.substring(a.range.last + 1).trim(); rest = rest.substring(0, a.range.first) }
        val who = cleanWho(rest)
        if (who.isEmpty()) return null
        return AppAction.Email(who, subject.replaceFirstChar { it.uppercase() }, body.replaceFirstChar { it.uppercase() })
    }

    private fun cleanWho(s: String) = s.trim().trim('"', '“', '”', ',').replace(rx("""^(?:to|my)\s+"""), "").replace(rx("""['’]s (?:phone|number|mobile)$"""), "").trim()
    private fun cleanPlace(s: String) = s.trim().replace(rx("""^(?:the\s+)?(?:nearest|closest)\s+"""), "").trim()

    private fun appName(s: String) = when (s.lowercase()) {
        "" -> ""
        "yt music", "youtube music" -> "YouTube Music"
        "youtube" -> "YouTube"
        "spotify" -> "Spotify"
        "apple music" -> "Apple Music"
        else -> s.replaceFirstChar { it.uppercase() }
    }

    private fun settingOf(w: String) = when {
        w.startsWith("wi") -> Setting.WIFI
        w == "bluetooth" -> Setting.BLUETOOTH
        w == "dnd" || w == "do not disturb" || w == "silent" -> Setting.DND
        w == "display" || w == "brightness" -> Setting.DISPLAY
        w == "location" || w == "gps" -> Setting.LOCATION
        w == "battery" || w == "battery saver" || w == "power saving" -> Setting.BATTERY
        w == "mobile data" || w == "data" -> Setting.DATA
        else -> Setting.VOLUME
    }

    /** A phone number typed in the command ("call 0803 123 4567", "+44 7700 900123"). */
    fun number(who: String): String? {
        val digits = who.filter { it.isDigit() || it == '+' }
        return if (digits.count { it.isDigit() } >= 5 && who.all { it.isDigit() || it in "+-() ." }) digits else null
    }

    fun emailAddress(who: String): String? = Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+""").find(who)?.value
}
