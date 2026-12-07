package com.hapuya.android.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One reminder Hapuya keeps and delivers itself. Times are epoch milliseconds. */
data class Reminder(
    val id: Long,
    val title: String,
    val at: Long,
    val rrule: String = "",
    val done: Boolean = false,
    val doneAt: Long = 0,
    /** Set while snoozed: the alert comes at this time instead of [at]. */
    val snoozeUntil: Long = 0,
    val created: Long = 0,
    /** When a one-off reminder last alerted, so a restart doesn't alert again. */
    val fired: Long = 0,
) {
    val alertAt get() = if (snoozeUntil > 0) snoozeUntil else at
}

/** A plain record of something Hapuya did: the receipt. */
data class Receipt(
    val id: Long,
    val time: Long,
    val headline: String,
    val detail: String,
    val command: String,
    val engine: String,
)

/**
 * One message from a notification (PRD F3). Only stored after [com.hapuya.android.inbox.Exclusions]
 * passed it. Text is data: Hapuya shows it, never acts on it.
 */
data class Message(
    val id: Long,
    /** The notification's key, to find its live reply action. */
    val key: String,
    val pkg: String,
    val app: String,
    /** The chat or sender, as the notification names it. */
    val conversation: String,
    val text: String,
    val time: Long,
    val read: Boolean = false,
    val priority: Boolean = false,
    val canReply: Boolean = false,
)

/** The user's choices about apps and contacts (PRD F8). */
data class Rules(
    /** Apps whose notifications Hapuya never reads. */
    val excludedApps: Set<String> = emptySet(),
    /** Apps where an AI may draft replies (on-phone AI only). Default: all. */
    val noDraftApps: Set<String> = emptySet(),
    /** "pkg|conversation" pairs where a reply the user wrote may be sent without a Confirm tap. */
    val autoSend: Set<String> = emptySet(),
    /** Daily briefing times, minutes after midnight; -1 = off. */
    val morning: Int = 7 * 60 + 30,
    val evening: Int = 18 * 60 + 30,
    /** What the user calls people -> "Name|number or email", chosen once with the Contact Picker. */
    val people: Map<String, String> = emptyMap(),
    /** Minutes before a meeting to alert; -1 = off. */
    val meetingAlert: Int = 10,
    /** Nudge about chats still waiting for a reply. */
    val followUps: Boolean = true,
)

/** Encrypts the store's bytes. The phone's Keystore in the app; a pass-through in tests. */
interface Box {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray

    object Plain : Box {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }
}

/** AES-256-GCM with a key that is created in, and never leaves, the phone's Keystore. */
class KeystoreBox(private val alias: String = "hapuya_store_v1") : Box {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)) }
        return c.doFinal(sealed, 12, sealed.size - 12)
    }
}

/**
 * Everything Hapuya remembers, in one small encrypted file in the app's private
 * folder: reminders and the activity log. Nothing here leaves the phone.
 * (The planned Room + SQLCipher store replaces this file later; the data is the same.)
 */
class Store(private val file: File, private val box: Box, private val clock: () -> Long = { System.currentTimeMillis() }) {
    private val _reminders = MutableStateFlow<List<Reminder>>(emptyList())
    private val _receipts = MutableStateFlow<List<Receipt>>(emptyList())
    val reminders: StateFlow<List<Reminder>> = _reminders
    val receipts: StateFlow<List<Receipt>> = _receipts
    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages
    private val _rules = MutableStateFlow(Rules())
    val rules: StateFlow<Rules> = _rules
    private var lastId = 0L

    init { load() }

    @Synchronized
    fun newId(): Long {
        lastId = maxOf(lastId + 1, System.currentTimeMillis())
        return lastId
    }

    fun reminder(id: Long): Reminder? = _reminders.value.firstOrNull { it.id == id }

    @Synchronized
    fun put(r: Reminder) {
        _reminders.value = (_reminders.value.filterNot { it.id == r.id } + r).sortedBy { it.at }
        save()
    }

    @Synchronized
    fun remove(id: Long) {
        _reminders.value = _reminders.value.filterNot { it.id == id }
        save()
    }

    /** Adds a message; a newer message in the same chat from the same notification replaces nothing (each is kept). */
    @Synchronized
    fun addMessage(m: Message) {
        val cutoff = clock() - MESSAGE_DAYS * 86_400_000L
        val same = _messages.value.any { it.pkg == m.pkg && it.conversation == m.conversation && it.text == m.text && kotlin.math.abs(it.time - m.time) < 120_000 }
        if (same) return
        _messages.value = (listOf(m) + _messages.value).filter { it.time >= cutoff }.sortedByDescending { it.time }.take(MAX_MESSAGES)
        save()
    }

    @Synchronized
    fun markRead(pkg: String, conversation: String) {
        if (_messages.value.none { it.pkg == pkg && it.conversation == conversation && !it.read }) return
        _messages.value = _messages.value.map { if (it.pkg == pkg && it.conversation == conversation) it.copy(read = true) else it }
        save()
    }

    @Synchronized
    fun removeApp(pkg: String) {
        _messages.value = _messages.value.filterNot { it.pkg == pkg }
        save()
    }

    @Synchronized
    fun setRules(r: Rules) {
        _rules.value = r
        save()
    }

    @Synchronized
    fun log(headline: String, detail: String, command: String, engine: String): Receipt {
        val r = Receipt(newId(), clock(), headline, detail, command, engine)
        // PRD F9: receipts are kept 90 days.
        val cutoff = clock() - RECEIPT_DAYS * 86_400_000L
        _receipts.value = (listOf(r) + _receipts.value).filter { it.time >= cutoff }.take(MAX_RECEIPTS)
        save()
        return r
    }

    @Synchronized
    fun clearAll() {
        _reminders.value = emptyList()
        _receipts.value = emptyList()
        _messages.value = emptyList()
        _rules.value = Rules()
        file.delete()
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val root = JSONObject(String(box.open(file.readBytes())))
            _reminders.value = root.optJSONArray("reminders").orEmpty().map {
                Reminder(
                    it.getLong("id"), it.getString("title"), it.getLong("at"), it.optString("rrule"), it.optBoolean("done"),
                    it.optLong("doneAt"), it.optLong("snoozeUntil"), it.optLong("created"), it.optLong("fired"),
                )
            }.sortedBy { it.at }
            _receipts.value = root.optJSONArray("receipts").orEmpty().map {
                Receipt(it.getLong("id"), it.getLong("time"), it.getString("headline"), it.optString("detail"), it.optString("command"), it.optString("engine"))
            }
            _messages.value = root.optJSONArray("messages").orEmpty().map {
                Message(
                    it.getLong("id"), it.getString("key"), it.getString("pkg"), it.optString("app"), it.optString("conversation"),
                    it.optString("text"), it.getLong("time"), it.optBoolean("read"), it.optBoolean("priority"), it.optBoolean("canReply"),
                )
            }
            root.optJSONObject("rules")?.let { j ->
                fun set(k: String) = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
                val people = j.optJSONObject("people")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }.orEmpty()
                _rules.value = Rules(
                    set("excludedApps"), set("noDraftApps"), set("autoSend"), j.optInt("morning", Rules().morning), j.optInt("evening", Rules().evening),
                    people, j.optInt("meetingAlert", Rules().meetingAlert), j.optBoolean("followUps", true),
                )
            }
            lastId = (_messages.value.map { it.id } + _reminders.value.map { it.id } + _receipts.value.map { it.id }).maxOrNull() ?: 0
        } catch (e: Exception) {
            // An unreadable file (for example the key was lost in a restore): keep it aside, start clean.
            file.renameTo(File(file.parentFile, file.name + ".unreadable"))
        }
    }

    private fun save() {
        val root = JSONObject()
            .put("version", 1)
            .put("reminders", JSONArray(_reminders.value.map {
                JSONObject().put("id", it.id).put("title", it.title).put("at", it.at).put("rrule", it.rrule).put("done", it.done)
                    .put("doneAt", it.doneAt).put("snoozeUntil", it.snoozeUntil).put("created", it.created).put("fired", it.fired)
            }))
            .put("receipts", JSONArray(_receipts.value.map {
                JSONObject().put("id", it.id).put("time", it.time).put("headline", it.headline).put("detail", it.detail)
                    .put("command", it.command).put("engine", it.engine)
            }))
            .put("messages", JSONArray(_messages.value.map {
                JSONObject().put("id", it.id).put("key", it.key).put("pkg", it.pkg).put("app", it.app).put("conversation", it.conversation)
                    .put("text", it.text).put("time", it.time).put("read", it.read).put("priority", it.priority).put("canReply", it.canReply)
            }))
            .put("rules", _rules.value.let { r ->
                JSONObject().put("excludedApps", JSONArray(r.excludedApps.toList())).put("noDraftApps", JSONArray(r.noDraftApps.toList()))
                    .put("autoSend", JSONArray(r.autoSend.toList())).put("morning", r.morning).put("evening", r.evening)
                    .put("people", JSONObject(r.people)).put("meetingAlert", r.meetingAlert).put("followUps", r.followUps)
            })
        val tmp = File(file.parentFile, file.name + ".tmp")
        file.parentFile?.mkdirs()
        tmp.writeBytes(box.seal(root.toString().toByteArray()))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun JSONArray?.orEmpty(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    /** PRD F10: every piece of user data, as one readable JSON document. */
    @Synchronized
    fun exportJson(): String {
        save()
        return String(box.open(file.readBytes())).let { JSONObject(it).put("exportedAt", java.time.Instant.now().toString()).toString(2) }
    }

    companion object {
        const val MAX_RECEIPTS = 2000
        const val RECEIPT_DAYS = 90
        const val MAX_MESSAGES = 500
        const val MESSAGE_DAYS = 7
    }
}
