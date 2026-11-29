package com.phoneuse.webapi

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.Json
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.Executors

/** Result of accepting an authenticated incoming automation webhook. */
data class WebhookTask(val id: String, val title: String)

/**
 * Authenticated loopback HTTP API and web panel.
 *
 * Security model: the server never binds outside loopback and every endpoint requires the random
 * bearer token. The token is shown only in the app's API tab for the device owner, never to models.
 */
class LocalApiServer(
    private val port: Int = 8765,
    private val tokenProvider: suspend () -> String,
    private val statusJson: suspend () -> String,
    private val tasksJson: suspend () -> String,
    private val enqueueWebhookTask: suspend (title: String, prompt: String, maxDurationMinutes: Int) -> WebhookTask,
) {
    private var server: HttpServer? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(Dispatchers.IO)

    val isRunning: Boolean get() = server != null
    val loopbackUrl: String get() = "http://127.0.0.1:$port"

    fun start(): String {
        if (server != null) return loopbackUrl
        val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 8)
        http.executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "opua-local-api").apply { isDaemon = true }
        }
        http.createContext("/") { exchange -> handle(exchange) }
        http.start()
        server = http
        return loopbackUrl
    }

    fun stop() {
        server?.stop(0)
        server = null
    }

    private fun handle(exchange: HttpExchange) {
        runBlocking {
            runCatching { route(exchange) }.onFailure {
                respond(exchange, 500, jsonObject("error" to JsonPrimitive(it.message ?: "internal error")))
            }
        }
        runCatching { exchange.close() }
    }

    private suspend fun route(exchange: HttpExchange) {
        val token = tokenProvider()
        if (!authorized(exchange, token)) {
            respond(exchange, 401, jsonObject("error" to JsonPrimitive("unauthorized; use Authorization: Bearer <token> or the tokenized panel URL")))
            return
        }
        val path = exchange.requestURI.path.orEmpty().trimEnd('/').ifEmpty { "/" }
        val method = exchange.requestMethod.uppercase()
        when {
            method == "GET" && path == "/" -> respond(exchange, 200, panelHtml(exchange.requestURI.rawQuery), "text/html; charset=utf-8")
            method == "GET" && path == "/api/status" -> respond(exchange, 200, statusJson())
            method == "GET" && path == "/api/tasks" -> respond(exchange, 200, tasksJson())
            method == "GET" && path == "/openapi.json" -> respond(exchange, 200, openApiJson())
            method == "POST" && path == "/api/webhooks/agent" -> webhookAgent(exchange)
            else -> respond(exchange, 404, jsonObject("error" to JsonPrimitive("not found")))
        }
    }

    private suspend fun webhookAgent(exchange: HttpExchange) {
        val body = exchange.requestBody.readBytes().toString(StandardCharsets.UTF_8)
        if (body.length > 64_000) {
            respond(exchange, 413, jsonObject("error" to JsonPrimitive("body too large")))
            return
        }
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val prompt = obj?.str("prompt")?.trim().orEmpty()
        if (obj == null || prompt.isBlank()) {
            respond(exchange, 400, jsonObject("error" to JsonPrimitive("JSON body requires non-empty prompt")))
            return
        }
        val title = obj.str("title")?.trim()?.take(96)?.ifEmpty { null } ?: prompt.take(48)
        val minutes = obj["max_duration_minutes"]?.jsonPrimitive?.intOrNull ?: 30
        val queued = enqueueWebhookTask(title, prompt, minutes)
        respond(exchange, 202, jsonObject(
            "accepted" to JsonPrimitive(true),
            "task_id" to JsonPrimitive(queued.id),
            "title" to JsonPrimitive(queued.title),
        ))
    }

    private fun authorized(exchange: HttpExchange, token: String): Boolean {
        val bearer = exchange.requestHeaders.getFirst("Authorization")
            ?.removePrefix("Bearer ")?.trim()
        if (!bearer.isNullOrEmpty() && constantTimeEquals(bearer, token)) return true
        val query = exchange.requestURI.rawQuery.orEmpty()
        val queryToken = query.split('&').firstOrNull { it.startsWith("token=") }?.substringAfter('=')
        return !queryToken.isNullOrEmpty() && constantTimeEquals(queryToken, token)
    }

    private fun constantTimeEquals(left: String, right: String): Boolean {
        val a = left.toByteArray(StandardCharsets.UTF_8)
        val b = right.toByteArray(StandardCharsets.UTF_8)
        var diff = a.size xor b.size
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) diff = diff or ((a.getOrElse(i) { 0 }).toInt() xor (b.getOrElse(i) { 0 }).toInt())
        return diff == 0
    }

    private fun panelHtml(query: String?): String {
        val suffix = if (query.isNullOrBlank()) "" else "?$query"
        return """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>OpenPhoneUse API</title><style>body{font-family:sans-serif;margin:20px;background:#111;color:#eee}pre{background:#222;padding:12px;border-radius:8px;overflow:auto}a{color:#8ab4ff}</style></head><body><h1>OpenPhoneUse Advanced Local API</h1><p>Loopback-only authenticated panel. Token never leave this device unless you copy it yourself.</p><p><a href="/api/status$suffix">/api/status</a> · <a href="/api/tasks$suffix">/api/tasks</a> · <a href="/openapi.json$suffix">/openapi.json</a></p><h2>Status</h2><pre id="s">loading…</pre><h2>Tasks</h2><pre id="t">loading…</pre><script>async function j(p){try{const r=await fetch(p);document.querySelector(p.includes('status')?'#s':'#t').textContent=JSON.stringify(await r.json(),null,2)}catch(e){document.querySelector(p.includes('status')?'#s':'#t').textContent=String(e)}}j('/api/status$suffix');j('/api/tasks$suffix');</script></body></html>"""
    }

    private fun openApiJson(): String = """
{
  "openapi":"3.0.3",
  "info":{"title":"OpenPhoneUse Advanced Local API","version":"2.0.0-alpha4"},
  "servers":[{"url":"$loopbackUrl"}],
  "paths":{
    "/api/status":{"get":{"summary":"Operational status","responses":{"200":{"description":"JSON status"}}}},
    "/api/tasks":{"get":{"summary":"Background task queue","responses":{"200":{"description":"JSON tasks"}}}},
    "/api/webhooks/agent":{"post":{"summary":"Enqueue an autonomous agent task","responses":{"202":{"description":"Accepted"},"400":{"description":"Invalid JSON"},"401":{"description":"Unauthorized"}}}}
  },
  "components":{"securitySchemes":{"bearerAuth":{"type":"http","scheme":"bearer"}}},
  "security":[{"bearerAuth":[]}]
}
""".trimIndent()

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun jsonObject(vararg entries: Pair<String, JsonPrimitive>): String =
        entries.joinToString(",", "{", "}") { "\"${it.first}\":${it.second}" }

    private fun respond(exchange: HttpExchange, status: Int, body: String, contentType: String = "application/json; charset=utf-8") {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", contentType)
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.responseHeaders.set("X-Content-Type-Options", "nosniff")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}
