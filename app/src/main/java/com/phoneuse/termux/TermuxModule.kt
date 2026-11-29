package com.phoneuse.termux

import com.phoneuse.agent.ToolContext
import com.phoneuse.agent.ToolModule
import com.phoneuse.agent.ToolResult
import com.phoneuse.agent.UserGate
import com.phoneuse.agent.int
import com.phoneuse.agent.prop
import com.phoneuse.agent.requireStr
import com.phoneuse.agent.schema
import com.phoneuse.agent.str
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import kotlinx.serialization.json.JsonObject

/**
 * Terminal tools backed by Termux RUN_COMMAND. Every call returns real stdout, stderr and exit state; commands never
 * go through visual accessibility automation. Destructive/system-changing commands are gated before they are sent.
 */
internal class TermuxModule(
    private val bridge: TermuxBridge?,
    private val gate: UserGate,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        val termux = bridge ?: return fail("Termux bridge is unavailable in this context")
        return try {
            when (name) {
                "termux_run" -> runOnce(termux, args)
                "termux_start" -> start(termux, args)
                "termux_status" -> status(args)
                "termux_cancel" -> cancel(termux, args)
                else -> fail("unknown tool $name")
            }
        } catch (e: TermuxException) {
            fail(e.message ?: "Termux error")
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        }
    }

    private suspend fun runOnce(termux: TermuxBridge, args: JsonObject): ToolResult {
        val command = args.requireStr("command")
        if (!authorized(command)) return ToolResult("DECLINED by user", null, null, null)
        val timeout = timeoutMs(args)
        val result = termux.execute(
            command,
            cwd = args.str("cwd"),
            stdin = args.str("stdin"),
            timeoutMs = timeout,
            label = args.str("label") ?: "OpenPhoneUse command",
        )
        return ok(format(result))
    }

    private suspend fun start(termux: TermuxBridge, args: JsonObject): ToolResult {
        val command = args.requireStr("command")
        if (!authorized(command)) return ToolResult("DECLINED by user", null, null, null)
        val job = TermuxJobCenter.start(
            termux,
            command,
            cwd = args.str("cwd"),
            stdin = args.str("stdin"),
            timeoutMs = timeoutMs(args),
            label = args.str("label") ?: command.lineSequence().first().take(80),
        )
        return ok("started Termux job ${job.id}\nUse termux_status with this id to read stdout, stderr and exit state.")
    }

    private fun status(args: JsonObject): ToolResult {
        TermuxJobCenter.pruneFinished()
        val id = args.str("id")
        if (id != null) {
            val job = TermuxJobCenter.get(id) ?: return fail("unknown or expired Termux job id: $id")
            return ok(limit(TermuxJobCenter.describe(job)))
        }
        val jobs = TermuxJobCenter.list()
        if (jobs.isEmpty()) return ok("no Termux jobs in this app process")
        return ok(jobs.joinToString("\n\n") { job ->
            val state = if (job.running) "running" else if (job.result.isCancelled) "cancelled" else "finished"
            "${job.id} · $state · ${job.label}"
        })
    }

    private fun cancel(termux: TermuxBridge, args: JsonObject): ToolResult {
        val id = args.requireStr("id")
        return if (TermuxJobCenter.cancel(termux, id)) ok("cancel requested for Termux job $id")
        else fail("unknown or expired Termux job id: $id")
    }

    private suspend fun authorized(command: String): Boolean {
        val risk = TermuxSafety.risk(command) ?: RiskCategory.CHANGE
        return gate.confirm(risk, "Run in Termux: ${clip(command)}")
    }

    private fun timeoutMs(args: JsonObject): Long {
        val seconds = args.int("timeout_seconds")?.toLong() ?: (TermuxBridge.DEFAULT_TIMEOUT_MS / 1000)
        return (seconds * 1000).coerceIn(1_000, TermuxBridge.MAX_TIMEOUT_MS)
    }

    private fun ok(output: String) = ToolResult(limit(output), null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)

    companion object {
        private const val MAX_OUTPUT_CHARS = 24_000

        fun format(result: TermuxResult): String {
            val head = buildString {
                append("exit: ").append(result.exitCode?.toString() ?: "unknown")
                if (result.timedOut) append(" (timed out; stop requested)")
                if (result.err != 0) append("\ntermux error: ").append(result.err)
                result.errmsg?.takeIf { it.isNotBlank() }?.let { append("\nerror: ").append(it) }
            }
            return head + "\nstdout:\n" + result.stdout.ifEmpty { "(empty)" } + "\nstderr:\n" + result.stderr.ifEmpty { "(empty)" }
        }

        fun limit(text: String): String =
            if (text.length <= MAX_OUTPUT_CHARS) text
            else text.take(MAX_OUTPUT_CHARS) + "\n… truncated ${text.length - MAX_OUTPUT_CHARS} characters"

        private fun clip(command: String): String =
            command.replace(Regex("\\s+"), " ").trim().let { if (it.length > 180) it.take(180) + "…" else it }

        private val commandProp = prop("string", "Shell command to execute inside Termux.")
        private val cwdProp = prop("string", "Working directory accessible to Termux. Default: Termux home. Shared-storage project paths usually start with /storage/emulated/0.")
        private val stdinProp = prop("string", "Optional standard input passed to the command.")
        private val timeoutProp = prop("integer", "Timeout in seconds, 1 to 21600. Default 120. Timed-out commands are asked to stop.")
        private val labelProp = prop("string", "Short human-readable label shown in Termux and job status.")

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "termux_run",
                "Run one shell command directly in Termux without visual automation and wait for it. Returns real stdout, stderr and exit code. Use for scripts, compilers, tests, package inspection and batch operations. Requires Termux and its Run Command permission; no root.",
                schema(
                    required = listOf("command"),
                    props = mapOf(
                        "command" to commandProp,
                        "cwd" to cwdProp,
                        "stdin" to stdinProp,
                        "timeout_seconds" to timeoutProp,
                        "label" to labelProp,
                    ),
                ),
            ),
            ToolSpec(
                "termux_start",
                "Start an independent long-running Termux command and return its job id immediately. Use termux_status to monitor it and termux_cancel to stop it. Suitable for builds, servers and watch processes.",
                schema(
                    required = listOf("command"),
                    props = mapOf(
                        "command" to commandProp,
                        "cwd" to cwdProp,
                        "stdin" to stdinProp,
                        "timeout_seconds" to timeoutProp,
                        "label" to labelProp,
                    ),
                ),
            ),
            ToolSpec(
                "termux_status",
                "Read the state and captured stdout/stderr/exit code of a Termux job started with termux_start. Without id, lists jobs known to this app process.",
                schema(
                    props = mapOf("id" to prop("string", "Termux job id returned by termux_start. Omit to list jobs.")),
                ),
            ),
            ToolSpec(
                "termux_cancel",
                "Ask Termux to terminate a job started with termux_start. Child processes that detached themselves may be outside Android's control.",
                schema(
                    required = listOf("id"),
                    props = mapOf("id" to prop("string", "Termux job id returned by termux_start.")),
                ),
            ),
        )
    }
}

/** High-risk shell fragments that must be confirmed before execution. */
internal object TermuxSafety {
    private val delete = Regex(
        """(?i)(^|[;&|]\s*)rm\s+[^\n;&|]*(-[a-z]*[rf][a-z]*|--recursive|--force)|\bmkfs(?:\.|\s)|\bdd\s+[^\n]*\bof=|\bformat\b|\bwipe\b""",
    )
    private val systemChange = Regex(
        """(?i)\b(pkg|apt|apt-get|pip|pip3|npm|pnpm|yarn|cargo|gem)\s+(install|uninstall|remove|upgrade|update)\b|\bchmod\s+[^\n]*-R|\bchown\s+[^\n]*-R|\breboot\b|\bshutdown\b""",
    )

    fun risk(command: String): RiskCategory? = when {
        delete.containsMatchIn(command) -> RiskCategory.DELETE
        systemChange.containsMatchIn(command) -> RiskCategory.CHANGE
        else -> null
    }
}
