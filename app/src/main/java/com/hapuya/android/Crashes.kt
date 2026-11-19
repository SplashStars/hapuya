package com.hapuya.android

import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File

/**
 * Crash reports without a crash service. The crash-free rate for Gate 4 comes from Google
 * Play's Android vitals, which Play collects for every app with no code in it. For the detail
 * of a crash, Hapuya keeps the last one on the phone and the user can choose to send it.
 *
 * Only code locations are kept: exception types and stack frames. Exception messages are left
 * out because they can contain user text (a reminder title, a chat line).
 */
object Crashes {
    private fun file(ctx: Context) = File(ctx.filesDir, "last-crash.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { file(app).writeText(report(app, e)) }
            previous?.uncaughtException(thread, e)
        }
    }

    fun report(ctx: Context, e: Throwable): String = buildString {
        val v = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        appendLine("Hapuya $v · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Time: ${java.time.Instant.now()}")
        var c: Throwable? = e
        var depth = 0
        while (c != null && depth++ < 5) {
            appendLine((if (depth > 1) "Caused by: " else "") + c.javaClass.name)
            c.stackTrace.take(40).forEach { appendLine("    at $it") }
            c = c.cause
        }
    }

    fun last(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.readText()

    fun clear(ctx: Context) { file(ctx).delete() }

    /** Opens the share sheet: the user picks how (email, chat) and to whom, and can read it first. */
    fun share(ctx: Context) {
        val text = last(ctx) ?: return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Hapuya problem report")
            .putExtra(Intent.EXTRA_TEXT, text)
        ctx.startActivity(Intent.createChooser(send, "Send problem report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
