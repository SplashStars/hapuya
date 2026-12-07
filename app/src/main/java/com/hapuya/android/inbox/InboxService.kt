package com.hapuya.android.inbox

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.hapuya.android.Graph
import com.hapuya.android.data.Message
import java.util.concurrent.ConcurrentHashMap

/**
 * PRD F3: reads notifications the user has allowed, drops excluded ones before any
 * write, and keeps each chat's live reply action in memory so Hapuya can answer it
 * (F4). Text is stored as data and is never turned into a command.
 */
class InboxService : NotificationListenerService() {

    override fun onCreate() { super.onCreate(); instance = this }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    override fun onListenerConnected() {
        connected = true
        runCatching { activeNotifications?.forEach(::take) }
    }

    override fun onListenerDisconnected() { connected = false }

    override fun onNotificationPosted(sbn: StatusBarNotification) { runCatching { take(sbn) } }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        replies.remove(sbn.key)
    }

    private fun take(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val pkg = sbn.packageName
        if (pkg == packageName || pkg == "android" || pkg.startsWith("com.android.systemui")) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return
        val ex = n.extras ?: return
        val conversation = (ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: ex.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
        val text = lastMessage(ex) ?: return
        if (conversation.isEmpty() && text.isEmpty()) return
        val g = Graph.get(this)
        // Excluded: dropped whole, before anything is written.
        if (Exclusions.check(pkg, conversation, text, g.store.rules.value.excludedApps) != null) return

        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        if (reply != null) replies[sbn.key] = reply
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val isChat = reply != null || n.category == Notification.CATEGORY_MESSAGE || ex.containsKey(Notification.EXTRA_MESSAGES)
        g.store.addMessage(
            Message(
                id = g.store.newId(), key = sbn.key, pkg = pkg, app = app, conversation = conversation.ifBlank { app },
                text = text, time = sbn.postTime, priority = isChat || pkg in MESSAGING, canReply = reply != null,
            ),
        )
    }

    /** The newest message line: MessagingStyle's last message, else the big text, else the text. */
    private fun lastMessage(ex: Bundle): String? {
        val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!msgs.isNullOrEmpty()) {
            val last = msgs.last() as? Bundle
            last?.getCharSequence("text")?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { t ->
                val sender = last.getCharSequence("sender")?.toString()?.trim()
                return if (!sender.isNullOrEmpty() && ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) "$sender: $t" else t
            }
        }
        return (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim()
    }

    companion object {
        @Volatile var connected = false
            private set

        /** Live reply actions, by notification key. Gone when the notification goes. */
        val replies = ConcurrentHashMap<String, Notification.Action>()

        private val MESSAGING = setOf(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
            "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.facebook.orca",
            "com.instagram.android", "com.discord", "com.Slack", "com.microsoft.teams", "com.google.android.gm",
            "com.viber.voip", "jp.naver.line.android", "com.skype.raider",
        )

        @Volatile private var instance: InboxService? = null

        /** Keys of the notifications still showing, or null when Hapuya can't see them right now. */
        fun activeKeys(): Set<String>? = runCatching { instance?.takeIf { connected }?.activeNotifications?.map { it.key }?.toSet() }.getOrNull()

        /** True when the user has turned on notification access for Hapuya. */
        fun hasAccess(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
            val me = ComponentName(ctx, InboxService::class.java).flattenToString()
            return flat.split(':').any { it.equals(me, ignoreCase = true) }
        }

        fun accessSettings(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /**
         * PRD F4: sends [text] through the chat's own reply action. Returns false when the
         * notification is gone (the reply action only lives while it shows).
         */
        fun reply(ctx: Context, key: String, text: String): Boolean {
            val action = replies[key] ?: return false
            val inputs = action.remoteInputs ?: return false
            val intent = Intent()
            val results = Bundle()
            inputs.forEach { results.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(inputs, intent, results)
            return runCatching { action.actionIntent.send(ctx, 0, intent); true }.getOrDefault(false)
        }
    }
}
