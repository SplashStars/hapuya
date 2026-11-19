package com.hapuya.android.core

import com.hapuya.tools.intenteval.Resolver
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Plain-language dates, times and repeat rules for the screens and notifications. */
object Fmt {
    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val DAY_YEAR = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
    private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

    fun time(t: LocalTime): String =
        if (I18n.english) t.format(TIME).lowercase(Locale.ENGLISH)
        else t.format(DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT).withLocale(I18n.locale))

    fun day(d: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, d)) {
        0L -> t("Today")
        1L -> t("Tomorrow")
        -1L -> t("Yesterday")
        else -> if (I18n.english) d.format(if (d.year == today.year) DAY else DAY_YEAR)
        else d.format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(I18n.locale))
    }

    fun longDay(d: LocalDate): String =
        if (I18n.english) d.format(LONG_DAY) else d.format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(I18n.locale))

    fun dateTime(dt: LocalDateTime, today: LocalDate): String = "${day(dt.toLocalDate(), today)}, ${time(dt.toLocalTime())}"

    /** "in 20 min", "in 3 hours", "in 2 days"; "" once it has passed or is far away. */
    fun away(dt: LocalDateTime, now: LocalDateTime): String {
        val mins = ChronoUnit.MINUTES.between(now, dt)
        if (!I18n.english) return ""
        return when {
            mins < 0 -> ""
            mins < 1 -> "now"
            mins < 60 -> "in $mins min"
            mins < 24 * 60 -> (mins / 60).let { h -> "in $h hour${if (h == 1L) "" else "s"}" + ((mins % 60).takeIf { it >= 10 && h < 3 }?.let { " $it min" } ?: "") }
            else -> ""
        }
    }

    fun length(minutes: Double): String {
        val secs = Math.round(minutes * 60)
        val h = secs / 3600; val m = (secs % 3600) / 60; val s = secs % 60
        return listOfNotNull(
            h.takeIf { it > 0 }?.let { "$it hr" },
            m.takeIf { it > 0 }?.let { "$it min" },
            s.takeIf { it > 0 }?.let { "$it sec" },
        ).joinToString(" ").ifEmpty { "0 min" }
    }

    private val DAY_NAMES = mapOf(
        "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY, "TH" to DayOfWeek.THURSDAY,
        "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
    )

    private fun ordinal(n: Int) = "$n" + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }

    /** "FREQ=WEEKLY;BYDAY=MO,WE" -> "Every Monday and Wednesday". "" for no rule. */
    fun repeats(rrule: String): String {
        if (rrule.isBlank()) return ""
        val p = Recurrence.parts(rrule)
        val n = p["INTERVAL"]?.toIntOrNull() ?: 1
        val days = p["BYDAY"]?.split(',')?.mapNotNull { DAY_NAMES[it.takeLast(2)] }.orEmpty()
        fun every(unit: String) = if (n == 1) "Every $unit" else if (n == 2) "Every other $unit" else "Every $n ${unit}s"
        return when (p["FREQ"]) {
            "MINUTELY" -> if (n == 1) "Every minute" else "Every $n minutes"
            "HOURLY" -> if (n == 1) "Every hour" else "Every $n hours"
            "DAILY" -> every("day")
            "WEEKLY" -> when {
                days.size == 5 && days.none { it == DayOfWeek.SATURDAY || it == DayOfWeek.SUNDAY } && n == 1 -> "Every weekday"
                days.toSet() == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) && n == 1 -> "Every weekend"
                days.isEmpty() -> every("week")
                else -> (if (n == 1) "Every " else if (n == 2) "Every other " else "Every $n weeks on ") +
                    days.map { it.getDisplayName(TextStyle.FULL, Locale.ENGLISH) }.let { d ->
                        if (d.size <= 1) d.joinToString() else d.dropLast(1).joinToString(", ") + " and " + d.last()
                    }
            }
            "MONTHLY" -> p["BYMONTHDAY"]?.toIntOrNull()?.let { if (it == -1) "Monthly on the last day" else "Monthly on the ${ordinal(it)}" } ?: every("month")
            "YEARLY" -> "Every year"
            else -> "Repeats"
        }
    }
}

/** Working out the next time a repeating reminder is due. */
object Recurrence {
    fun parts(rrule: String): Map<String, String> = rrule.removePrefix("RRULE:").split(';').filter { it.contains('=') }
        .associate { it.substringBefore('=').trim().uppercase() to it.substringAfter('=').trim().uppercase() }

    /** The first occurrence after both [last] (the one that just fired) and [now]. Null if the rule can't be read. */
    fun next(rrule: String, last: LocalDateTime, now: LocalDateTime): LocalDateTime? {
        if (rrule.isBlank()) return null
        val p = parts(rrule)
        val n = (p["INTERVAL"]?.toLongOrNull() ?: 1).coerceAtLeast(1)
        val step: ((LocalDateTime) -> LocalDateTime)? = when (p["FREQ"]) {
            "MINUTELY" -> { t -> t.plusMinutes(n) }
            "HOURLY" -> { t -> t.plusHours(n) }
            "DAILY" -> if (n > 1) { t -> t.plusDays(n) } else null
            "WEEKLY" -> if (n > 1) { t -> t.plusWeeks(n) } else null
            "MONTHLY" -> if (n > 1) { t -> t.plusMonths(n) } else null
            "YEARLY" -> if (n > 1) { t -> t.plusYears(n) } else null
            else -> return null
        }
        if (step != null) {
            var t = step(last)
            var guard = 0
            while (t <= now && guard++ < 100_000) t = step(t)
            return t
        }
        val from = if (last > now) last else now
        return Resolver.firstOccurrence(rrule, last.toLocalTime(), from)
    }
}
