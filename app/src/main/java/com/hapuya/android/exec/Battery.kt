package com.hapuya.android.exec

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * PRD F2: guided battery-exemption set-up. Several phone makers stop apps in the background
 * to save battery, which can delay reminders. Hapuya never asks for the restricted
 * "ignore battery optimisations" permission; it explains the steps for this brand and opens
 * the phone's own settings screen, where the user decides.
 */
object Battery {
    /** Brands known to hold back background apps (dontkillmyapp.com), incl. those common in Nigeria. */
    private val AGGRESSIVE = setOf(
        "samsung", "xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "realme", "vivo", "oneplus",
        "tecno", "infinix", "itel", "meizu", "asus", "nokia", "motorola", "lenovo",
    )

    fun brand(): String = (Build.MANUFACTURER ?: "").lowercase()

    fun aggressive(): Boolean = brand() in AGGRESSIVE

    fun exempt(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true

    /** The steps for this phone, in English (the screen translates them). */
    fun steps(): List<String> = when (brand()) {
        "samsung" -> listOf(
            "Open Settings > Battery > Background usage limits.",
            "Tap Never sleeping apps, then + and pick Hapuya.",
            "Back in Hapuya's app info: Battery > Unrestricted.",
        )
        "xiaomi", "redmi", "poco" -> listOf(
            "Open Hapuya's app info > Battery saver > No restrictions.",
            "In the same screen turn on Autostart.",
            "In Recent apps, pull Hapuya down to lock it.",
        )
        "huawei", "honor" -> listOf(
            "Open Settings > Battery > App launch.",
            "Find Hapuya, switch off Manage automatically, and keep all three switches on.",
        )
        "oppo", "realme", "oneplus" -> listOf(
            "Open Hapuya's app info > Battery usage.",
            "Allow background activity and turn off Optimise battery use.",
        )
        "vivo" -> listOf(
            "Open Settings > Battery > Background power consumption management.",
            "Set Hapuya to Allow.",
        )
        "tecno", "infinix", "itel" -> listOf(
            "Open Phone Master (or Settings) > App management > Auto-start, and allow Hapuya.",
            "Open Hapuya's app info > Battery > Unrestricted.",
        )
        else -> listOf(
            "Open Hapuya's app info > Battery.",
            "Choose Unrestricted (or Don't optimise).",
        )
    }

    /** The phone's list of battery-optimised apps, or Hapuya's app info if that screen is missing. */
    fun open(ctx: Context) {
        val tries = listOf(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
        for (i in tries) if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}
