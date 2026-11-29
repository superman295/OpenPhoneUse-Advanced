package com.phoneuse.github

import android.content.Context
import com.phoneuse.app.SettingsStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class GitHubException(message: String, val status: Int? = null) : Exception(message)

/** Minimal authenticated GitHub REST client used by the agent tools. Tokens are read from encrypted settings only. */
class GitHubClient(
    context: Context,
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
) {
    private val settings = SettingsStore(context.applicationContext)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun hasToken(): Boolean = !settings.readSecret(KEY_TOKEN).isNullOrBlank()

    suspend fun saveToken(token: String?) = settings.writeSecret(KEY_TOKEN, token?.trim()?.ifEmpty { null })

    private suspend fun request(method: String, path: String, body: JsonObject? = null): JsonObject {
        val token = settings.readSecret(KEY_TOKEN)?.takeIf { it.isNotBlank() }
            ?: throw GitHubException("GitHub token is not configured in the app settings")
        val url = if (path.startsWith("http")) path else API + path
        val builder = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("Authorization", "Bearer $token")
        if (body != null) builder.method(method, body.toString().toRequestBody(JSON_TYPE)) else builder.method(method, null)
        return withContext(Dispatchers.IO) {
            http.newCall(builder.build()).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw GitHubException("GitHub HTTP ${r.code}: ${message(text)}", r.code)
                if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text) as? JsonObject ?: JsonObject(mapOf("items" to json.parseToJsonElement(text)))
            }
        }
    }

    private suspend fun requestArray(path: String): JsonArray {
        val token = settings.readSecret(KEY_TOKEN)?.takeIf { it.isNotBlank() }
            ?: throw GitHubException("GitHub token is not configured in the app settings")
        val request = Request.Builder().url(API + path)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("Authorization", "Bearer $token").build()
        return withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw GitHubException("GitHub HTTP ${r.code}: ${message(text)}", r.code)
                json.parseToJsonElement(text) as? JsonArray ?: JsonArray(emptyList())
            }
        }
    }

    suspend fun user(): String {
        val o = request("GET", "/user")
        return "authenticated as ${o.str("login")} · ${o.str("name") ?: ""}"
    }

    suspend fun repos(limit: Int): String {
        val rows = requestArray("/user/repos?per_page=${limit.coerceIn(1, 100)}&sort=updated")
        return rows.mapNotNull { (it as? JsonObject) }.joinToString("\n") { o ->
            "${o.str("full_name")} · ${o.str("language") ?: "unknown"} · updated ${o.str("updated_at")} · ${o.str("html_url")}"
        }.ifEmpty { "no repositories" }
    }

    suspend fun getFile(repoInput: String, path: String, ref: String?): String {
        val repo = cleanRepo(repoInput)
        val q = ref?.takeIf { it.isNotBlank() }?.let { "?ref=${enc(it)}" } ?: ""
        val o = request("GET", "/repos/$repo/contents/${path.trimStart('/')}$q")
        val encoded = o.str("content")?.replace("\n", "") ?: throw GitHubException("path is not a file or response has no content")
        val text = String(java.util.Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        return "sha: ${o.str("sha")}\ncontent:\n$text"
    }

    suspend fun putFile(repoInput: String, path: String, content: String, message: String, branch: String?, sha: String?): String {
        val repo = cleanRepo(repoInput)
        val body = buildJsonObject {
            put("message", message)
            put("content", java.util.Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)))
            branch?.takeIf { it.isNotBlank() }?.let { put("branch", it) }
            sha?.takeIf { it.isNotBlank() }?.let { put("sha", it) }
        }
        val o = request("PUT", "/repos/$repo/contents/${path.trimStart('/')}", body)
        val c = o["content"] as? JsonObject
        return "written ${c?.str("path") ?: path} · ${c?.str("html_url") ?: ""}"
    }

    suspend fun createBranch(repoInput: String, branch: String, from: String): String {
        val repo = cleanRepo(repoInput)
        val ref = request("GET", "/repos/$repo/git/ref/heads/${enc(from)}")
        val obj = ref["object"] as? JsonObject ?: throw GitHubException("base branch not found")
        val sha = obj.str("sha") ?: throw GitHubException("base branch has no sha")
        request("POST", "/repos/$repo/git/refs", buildJsonObject {
            put("ref", "refs/heads/$branch")
            put("sha", sha)
        })
        return "created branch $branch from $from"
    }

    suspend fun createPr(repoInput: String, title: String, head: String, base: String, body: String): String {
        val repo = cleanRepo(repoInput)
        val o = request("POST", "/repos/$repo/pulls", buildJsonObject {
            put("title", title); put("head", head); put("base", base); put("body", body)
        })
        return "PR #${o.str("number")}: ${o.str("html_url")}"
    }

    suspend fun dispatchWorkflow(repoInput: String, workflow: String, ref: String): String {
        val repo = cleanRepo(repoInput)
        request("POST", "/repos/$repo/actions/workflows/$workflow/dispatches", buildJsonObject { put("ref", ref) })
        return "workflow $workflow dispatched on $ref"
    }

    suspend fun workflowRuns(repoInput: String, limit: Int): String {
        val repo = cleanRepo(repoInput)
        val o = request("GET", "/repos/$repo/actions/runs?per_page=${limit.coerceIn(1, 30)}")
        val rows = o["workflow_runs"] as? JsonArray ?: return "no workflow runs"
        return rows.mapNotNull { it as? JsonObject }.joinToString("\n") { r ->
            "#${r.str("run_number")} ${r.str("name")} · ${r.str("status")}/${r.str("conclusion")} · ${r.str("head_branch")} · ${r.str("html_url")}"
        }.ifEmpty { "no workflow runs" }
    }

    suspend fun runLogs(repoInput: String, runId: String): String {
        val repo = cleanRepo(repoInput)
        // GitHub returns a zip for full logs; use the jobs endpoint for stable machine-readable failure summaries.
        val o = request("GET", "/repos/$repo/actions/runs/$runId/jobs?per_page=100")
        val rows = o["jobs"] as? JsonArray ?: return "no jobs"
        return rows.mapNotNull { it as? JsonObject }.joinToString("\n\n") { job ->
            val steps = (job["steps"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.joinToString("\n") { s ->
                "  ${s.str("number")}. ${s.str("name")}: ${s.str("status")}/${s.str("conclusion")}"
            }.orEmpty()
            "${job.str("name")}: ${job.str("status")}/${job.str("conclusion")}\n$steps\n${job.str("html_url")}"
        }
    }

    private fun cleanRepo(value: String): String {
        val clean = value.trim()
        if (!clean.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) throw GitHubException("repo must be owner/name")
        return clean
    }

    private fun message(body: String): String = try {
        val parsed = json.parseToJsonElement(body)
        if (parsed is JsonObject) parsed.str("message") ?: body.take(300) else body.take(300)
    } catch (_: Exception) { body.take(300) }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8.name())

    companion object {
        const val KEY_TOKEN = "github_token"
        private const val API = "https://api.github.com"
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
