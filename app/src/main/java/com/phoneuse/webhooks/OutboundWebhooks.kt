package com.phoneuse.webhooks

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
data class OutboundWebhook(
    val id: String = "wh_" + UUID.randomUUID().toString().take(8),
    val name: String,
    val url: String,
    val secret: String = "",
    val events: List<String> = listOf("task.completed", "task.failed", "task.enqueued"),
    val enabled: Boolean = true,
    val createdAtMs: Long = 0L,
)

class OutboundWebhookStore(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()
    private var loaded = false
    private var hooks = listOf<OutboundWebhook>()

    suspend fun load(): List<OutboundWebhook> = mutex.withLock { ensure(); hooks }
    suspend fun add(name: String, url: String, secret: String, events: List<String>): OutboundWebhook = mutex.withLock {
        ensure()
        validate(url)
        require(name.isNotBlank()) { "name required" }
        require(events.isNotEmpty() && events.all { it.matches(Regex("^[a-z][a-z0-9_.-]{1,60}$")) }) { "invalid events" }
        val hook = OutboundWebhook(name = name.trim(), url = url.trim(), secret = secret, events = events.distinct(), createdAtMs = now())
        hooks = (hooks + hook).takeLast(30)
        save()
        hook
    }
    suspend fun delete(id: String): Boolean = mutex.withLock {
        ensure(); val before = hooks.size; hooks = hooks.filterNot { it.id == id }; val changed = hooks.size != before; if (changed) save(); changed
    }
    suspend fun matching(event: String): List<OutboundWebhook> = mutex.withLock { ensure(); hooks.filter { it.enabled && event in it.events } }

    private fun ensure() {
        if (!loaded) {
            if (file.isFile) runCatching { hooks = json.decodeFromString(file.readText()) }
            loaded = true
        }
    }
    private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(hooks))
        tmp.renameTo(file)
    }
    companion object {
        fun validate(url: String) {
            val parsed = url.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException("invalid webhook URL")
            require(parsed.scheme == "https" || parsed.host in setOf("localhost", "127.0.0.1")) { "webhooks require https, except loopback testing" }
        }
    }
}

/** Best-effort signed outbound dispatcher with bounded retries; deliveries are intentionally not claimed as durable across process death. */
class OutboundWebhookDispatcher(
    private val store: OutboundWebhookStore,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun emit(event: String, payloadJson: String) {
        scope.launch(Dispatchers.IO) {
            store.matching(event).forEach { hook -> deliverWithRetries(hook, event, payloadJson) }
        }
    }

    private suspend fun deliverWithRetries(hook: OutboundWebhook, event: String, payloadJson: String) {
        repeat(3) { attempt ->
            if (deliver(hook, event, payloadJson)) return
            delay((attempt + 1) * 2_000L)
        }
    }

    private fun deliver(hook: OutboundWebhook, event: String, payloadJson: String): Boolean = runCatching {
        val body = "{\"event\":\"$event\",\"timestamp\":${now()},\"data\":$payloadJson}"
        val conn = (URL(hook.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", "OpenPhoneUse-Advanced-Webhook/2.0")
            setRequestProperty("X-OPUA-Event", event)
            if (hook.secret.isNotBlank()) setRequestProperty("X-OPUA-Signature", "sha256=" + hmac(hook.secret, body))
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        conn.responseCode in 200..299
    }.getOrDefault(false)

    private fun hmac(secret: String, body: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
