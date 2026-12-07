package com.hapuya.android.exec

import android.Manifest
import android.app.NotificationManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import com.hapuya.android.core.Plan
import com.hapuya.android.core.Recurrence
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class EventRow(val title: String, val begin: LocalDateTime, val end: LocalDateTime, val allDay: Boolean)

/** The phone's own apps and settings that Hapuya uses: Clock, Calendar, notifications. */
interface Phone {
    /** Hands an alarm to the Clock app without leaving Hapuya. False if no clock app accepts it. */
    fun setAlarm(at: LocalDateTime, label: String, rrule: String): Boolean
    fun setTimer(seconds: Int, label: String): Boolean
    fun hasCalendarAccess(): Boolean
    /** Adds the event to the user's main calendar. Null if there is no calendar to write to. */
    fun insertEvent(plan: Plan): Long?
    fun deleteEvent(id: Long)
    fun eventExists(id: Long): Boolean
    fun events(day: LocalDate): List<EventRow>
    /** Opens the Calendar app's "new event" screen with the details filled in. */
    fun openCalendarDraft(plan: Plan): Boolean
    fun openEvent(id: Long)
    fun openClock(timers: Boolean)
    fun notificationsOn(): Boolean
    /** PRD F4: answers a chat through its notification's own reply action. False if that notification is gone. */
    fun reply(key: String, text: String): Boolean
    fun hasNotificationAccess(): Boolean
    /** True when the phone won't hold Hapuya back to save battery (or the brand doesn't need it). */
    fun batteryOk(): Boolean = true

    /** Other apps (calls, messages, maps, music…) through public intents. Null = nothing could do it. */
    fun perform(a: com.hapuya.android.core.AppAction, target: String = ""): String? = null
    /** An installed app matching the name the user said. */
    fun findApp(name: String): AppInfo? = null
    /** True once the user let Hapuya place calls itself (otherwise the dialler opens with the number). */
    fun canCall(): Boolean = false
    /** Timed events between two moments, with their place and any video-call link. */
    fun meetings(from: LocalDateTime, to: LocalDateTime): List<Meeting> = emptyList()
}

class AndroidPhone(private val ctx: Context) : Phone {
    private fun start(i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: Exception) { false }

    override fun setAlarm(at: LocalDateTime, label: String, rrule: String): Boolean {
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, at.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        alarmDays(rrule)?.let { i.putExtra(AlarmClock.EXTRA_DAYS, it) }
        return start(i)
    }

    /** "every weekday" / "every day" -> the Clock app's repeat days. */
    private fun alarmDays(rrule: String): ArrayList<Int>? {
        if (rrule.isBlank()) return null
        val p = Recurrence.parts(rrule)
        val map = mapOf(
            "MO" to Calendar.MONDAY, "TU" to Calendar.TUESDAY, "WE" to Calendar.WEDNESDAY, "TH" to Calendar.THURSDAY,
            "FR" to Calendar.FRIDAY, "SA" to Calendar.SATURDAY, "SU" to Calendar.SUNDAY,
        )
        return when (p["FREQ"]) {
            "DAILY" -> ArrayList(map.values)
            "WEEKLY" -> p["BYDAY"]?.split(',')?.mapNotNull { map[it.takeLast(2)] }?.takeIf { it.isNotEmpty() }?.let { ArrayList(it) }
            else -> null
        }
    }

    override fun setTimer(seconds: Int, label: String): Boolean = start(
        Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
    )

    override fun hasCalendarAccess() =
        ctx.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun mainCalendar(): Long? {
        ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}", null,
            "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars._ID} ASC",
        )?.use { if (it.moveToFirst()) return it.getLong(0) }
        return null
    }

    private fun times(plan: Plan): Triple<Long, Long, Boolean>? {
        plan.at?.let {
            val begin = it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            return Triple(begin, begin + ((plan.minutes ?: 60.0) * 60_000).roundToLong(), false)
        }
        plan.day?.let {
            val begin = it.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            return Triple(begin, begin + 24 * 3_600_000L, true)
        }
        return null
    }

    override fun insertEvent(plan: Plan): Long? {
        if (!hasCalendarAccess()) return null
        val cal = mainCalendar() ?: return null
        val (begin, end, allDay) = times(plan) ?: return null
        val v = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, cal)
            put(CalendarContract.Events.TITLE, plan.title)
            put(CalendarContract.Events.DTSTART, begin)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (allDay) "UTC" else ZoneId.systemDefault().id)
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            if (plan.rrule.isBlank()) put(CalendarContract.Events.DTEND, end) else {
                put(CalendarContract.Events.RRULE, plan.rrule)
                put(CalendarContract.Events.DURATION, if (allDay) "P1D" else "PT${((end - begin) / 60_000)}M")
            }
        }
        return ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)?.let { ContentUris.parseId(it) }
    }

    override fun eventExists(id: Long): Boolean {
        if (!hasCalendarAccess()) return false
        ctx.contentResolver.query(
            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), arrayOf(CalendarContract.Events._ID), null, null, null,
        )?.use { return it.count > 0 }
        return false
    }

    override fun deleteEvent(id: Long) {
        if (hasCalendarAccess()) ctx.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null)
    }

    override fun meetings(from: LocalDateTime, to: LocalDateTime): List<Meeting> {
        if (!hasCalendarAccess()) return emptyList()
        val zone = ZoneId.systemDefault()
        val a = from.atZone(zone).toInstant().toEpochMilli()
        val b = to.atZone(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, a); ContentUris.appendId(it, b) }.build()
        val out = mutableListOf<Meeting>()
        val cols = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION,
        )
        runCatching {
            ctx.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(4) == 1) continue
                    val loc = c.getString(5).orEmpty()
                    val link = MEETING_LINK.find(loc)?.value ?: MEETING_LINK.find(c.getString(6).orEmpty())?.value.orEmpty()
                    out += Meeting(
                        c.getLong(0), c.getString(1).orEmpty().ifBlank { "(No title)" },
                        LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(2)), zone), LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(3)), zone),
                        loc, link,
                    )
                }
            }
        }
        return out
    }

    override fun events(day: LocalDate): List<EventRow> {
        if (!hasCalendarAccess()) return emptyList()
        val zone = ZoneId.systemDefault()
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, to - 1) }.build()
        val out = mutableListOf<EventRow>()
        ctx.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY), null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext()) {
                val allDay = c.getInt(3) == 1
                val z = if (allDay) ZoneOffset.UTC else zone
                val b = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(1)), z)
                // An all-day event is stored in UTC; keep only the ones that really fall on this day.
                if (allDay && b.toLocalDate() != day) continue
                out += EventRow(c.getString(0).orEmpty().ifBlank { "(No title)" }, b, LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(c.getLong(2)), z), allDay)
            }
        }
        return out
    }

    override fun openCalendarDraft(plan: Plan): Boolean {
        val (begin, end, allDay) = times(plan) ?: return false
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, plan.title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, allDay)
        if (plan.rrule.isNotBlank()) i.putExtra(CalendarContract.Events.RRULE, plan.rrule)
        return start(i)
    }

    override fun openEvent(id: Long) {
        start(Intent(Intent.ACTION_VIEW).setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id)))
    }

    override fun openClock(timers: Boolean) {
        if (!start(Intent(if (timers) AlarmClock.ACTION_SHOW_TIMERS else AlarmClock.ACTION_SHOW_ALARMS))) start(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }

    override fun notificationsOn() = ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    override fun reply(key: String, text: String) = com.hapuya.android.inbox.InboxService.reply(ctx, key, text)
    override fun hasNotificationAccess() = com.hapuya.android.inbox.InboxService.hasAccess(ctx)
    override fun batteryOk() = !Battery.aggressive() || Battery.exempt(ctx)
    private val apps by lazy { AppDoer(ctx) }
    override fun perform(a: com.hapuya.android.core.AppAction, target: String) = apps.perform(a, target)
    override fun findApp(name: String) = apps.find(name)
    override fun canCall() = apps.canCall()
}

fun secondsOf(minutes: Double) = (minutes * 60).roundToInt()

/** Opens this app's page in the phone's settings (to turn notifications back on). */
fun appSettingsIntent(ctx: Context): Intent =
    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
