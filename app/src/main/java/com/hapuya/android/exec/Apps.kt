package com.hapuya.android.exec

import android.Manifest
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import com.hapuya.android.core.AppAction
import com.hapuya.android.core.Setting
import com.hapuya.android.core.Via
import java.util.Locale

/** An app that opens from the home screen. */
data class AppInfo(val label: String, val pkg: String)

/**
 * Carries out [AppAction]s with Android's public intents: the other app opens with the
 * details filled in, and anything that sends or pays is finished by the user in that app.
 */
class AppDoer(private val ctx: Context) {
    private val pm = ctx.packageManager

    private fun start(i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

    fun has(pkg: String): Boolean = try { pm.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    fun apps(): List<AppInfo> = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != ctx.packageName }
        .distinctBy { it.pkg }

    fun find(name: String): AppInfo? {
        val n = norm(name)
        if (n.isEmpty()) return null
        val all = apps()
        ALIASES[n]?.let { pkgs -> pkgs.firstNotNullOfOrNull { p -> all.firstOrNull { it.pkg == p } }?.let { return it } }
        return all.firstOrNull { norm(it.label) == n }
            ?: all.firstOrNull { norm(it.label).startsWith(n) }
            ?: all.firstOrNull { norm(it.label).split(' ').any { w -> w == n } }
            ?: all.firstOrNull { n.length >= 4 && norm(it.label).contains(n) }
    }

    fun canCall() = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** Does it. Returns the receipt's headline, or null when no app could take it. */
    fun perform(a: AppAction, target: String): String? = when (a) {
        is AppAction.OpenApp -> find(a.name)?.let { app -> pm.getLaunchIntentForPackage(app.pkg)?.let { if (start(it)) com.hapuya.android.core.t("Opened %s").replace("%s", app.label) else null } }
        is AppAction.Call -> {
            val direct = canCall()
            if (start(Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", target, null)))) (if (direct) "Calling" else "Ready to call") else null
        }
        is AppAction.Message -> message(a, target)
        is AppAction.Email -> {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(target)))
                .putExtra(Intent.EXTRA_SUBJECT, a.subject).putExtra(Intent.EXTRA_TEXT, a.body)
            if (start(i)) "Written in your email app" else null
        }
        is AppAction.Navigate -> {
            val maps = "com.google.android.apps.maps"
            val q = Uri.encode(a.place)
            val i = if (a.nearby || !has(maps)) Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q"))
            else Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q")).setPackage(maps)
            if (start(i)) (if (a.nearby) "Showing places near you" else "Directions started") else null
        }
        is AppAction.Search -> {
            val ok = start(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, a.query))
                || start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(a.query))))
            if (ok) "Searched the web" else null
        }
        is AppAction.Play -> play(a)
        is AppAction.Torch -> torch(a.on)
        is AppAction.Camera -> {
            val i = Intent(if (a.video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            if (a.selfie) i.putExtra("android.intent.extras.CAMERA_FACING", 1).putExtra("android.intent.extras.LENS_FACING_FRONT", 1).putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            if (start(i)) "Camera open" else null
        }
        is AppAction.OpenSetting -> setting(a.setting)
        is AppAction.Volume -> {
            val am = ctx.getSystemService(AudioManager::class.java)
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (a.change > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            if (a.change > 0) "Volume up" else "Volume down"
        }
    }

    private fun message(a: AppAction.Message, target: String): String? = when (a.via) {
        Via.WHATSAPP -> {
            val digits = international(target).filter { it.isDigit() }
            val url = "https://api.whatsapp.com/send?phone=$digits" + if (a.body.isNotEmpty()) "&text=" + Uri.encode(a.body) else ""
            val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull(::has)
            if (pkg != null && start(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg))) "Written in WhatsApp" else null
        }
        Via.TELEGRAM -> {
            val pkg = listOf("org.telegram.messenger", "org.telegram.messenger.web").firstOrNull(::has)
            if (pkg != null && start(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.body).setPackage(pkg))) "Written in Telegram" else null
        }
        else -> {
            val i = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", target, null)).putExtra("sms_body", a.body)
            if (start(i)) "Written in Messages" else null
        }
    }

    private fun play(a: AppAction.Play): String? {
        val q = a.query
        val ok = when (a.app) {
            "YouTube" -> start(Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", q))
                || start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))))
            "Spotify" -> start(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage("com.spotify.music").putExtra(SearchManager.QUERY, q))
                || start(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q))))
            "YouTube Music" -> start(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage("com.google.android.apps.youtube.music").putExtra(SearchManager.QUERY, q))
            else -> start(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, q).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*"))
                || start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))))
        }
        return if (ok) "Playing" else null
    }

    private fun torch(on: Boolean): String? = try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        if (id == null) null else { cm.setTorchMode(id, on); if (on) "Torch on" else "Torch off" }
    } catch (_: Exception) { null }

    private fun setting(s: Setting): String? {
        val actions = when (s) {
            Setting.WIFI -> listOf(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS)
            Setting.BLUETOOTH -> listOf(Settings.ACTION_BLUETOOTH_SETTINGS)
            Setting.VOLUME -> listOf(Settings.Panel.ACTION_VOLUME, Settings.ACTION_SOUND_SETTINGS)
            Setting.DND -> listOf("android.settings.ZEN_MODE_SETTINGS", Settings.ACTION_SOUND_SETTINGS)
            Setting.DISPLAY -> listOf(Settings.ACTION_DISPLAY_SETTINGS)
            Setting.BATTERY -> listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            Setting.LOCATION -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            Setting.DATA -> listOf(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_DATA_ROAMING_SETTINGS)
        }
        return if (actions.any { start(Intent(it)) }) com.hapuya.android.core.t("%s settings open").replace("%s", com.hapuya.android.core.t(s.label)) else null
    }

    /** "0803 123 4567" -> "+2348031234567", using the SIM's country. */
    private fun international(number: String): String {
        if (number.startsWith("+")) return number
        if (number.startsWith("00")) return "+" + number.drop(2)
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val country = (tm?.simCountryIso?.takeIf { it.isNotBlank() } ?: tm?.networkCountryIso?.takeIf { it.isNotBlank() } ?: Locale.getDefault().country).uppercase()
        return PhoneNumberUtils.formatNumberToE164(number, country) ?: number
    }

    companion object {
        fun norm(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]"), "").replace(Regex("\\s+"), " ").trim()

        /** Everyday names for apps whose label differs from what people say. */
        val ALIASES = mapOf(
            "maps" to listOf("com.google.android.apps.maps"), "google maps" to listOf("com.google.android.apps.maps"),
            "gmail" to listOf("com.google.android.gm"), "email" to listOf("com.google.android.gm", "com.microsoft.office.outlook", "com.samsung.android.email.provider"),
            "mail" to listOf("com.google.android.gm", "com.microsoft.office.outlook"),
            "youtube" to listOf("com.google.android.youtube"), "chrome" to listOf("com.android.chrome"),
            "browser" to listOf("com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox"), "internet" to listOf("com.sec.android.app.sbrowser", "com.android.chrome"),
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"), "telegram" to listOf("org.telegram.messenger"),
            "settings" to listOf("com.android.settings"), "phone" to listOf("com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer"),
            "dialer" to listOf("com.google.android.dialer", "com.samsung.android.dialer"),
            "messages" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"), "sms" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"),
            "calendar" to listOf("com.google.android.calendar", "com.samsung.android.calendar"), "clock" to listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage"),
            "photos" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d"), "gallery" to listOf("com.sec.android.gallery3d", "com.google.android.apps.photos"),
            "play store" to listOf("com.android.vending"), "store" to listOf("com.android.vending"),
            "files" to listOf("com.google.android.apps.nbu.files", "com.sec.android.app.myfiles"), "my files" to listOf("com.sec.android.app.myfiles"),
            "calculator" to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator"),
            "contacts" to listOf("com.google.android.contacts", "com.samsung.android.app.contacts"),
            "x" to listOf("com.twitter.android"), "twitter" to listOf("com.twitter.android"), "instagram" to listOf("com.instagram.android"),
            "facebook" to listOf("com.facebook.katana"), "linkedin" to listOf("com.linkedin.android"), "spotify" to listOf("com.spotify.music"),
            "uber" to listOf("com.ubercab"), "bolt" to listOf("ee.mtakso.client"), "teams" to listOf("com.microsoft.teams"),
            "zoom" to listOf("us.zoom.videomeetings"), "outlook" to listOf("com.microsoft.office.outlook"), "slack" to listOf("com.Slack"),
            "notes" to listOf("com.google.android.keep", "com.samsung.android.app.notes"), "keep" to listOf("com.google.android.keep"),
            "drive" to listOf("com.google.android.apps.docs"), "meet" to listOf("com.google.android.apps.tachyon", "com.google.android.apps.meetings"),
        )
    }
}
