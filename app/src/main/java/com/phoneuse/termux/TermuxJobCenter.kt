package com.phoneuse.termux

import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Process-local state of an asynchronous Termux execution. */
data class TermuxJob(
    val id: String,
    val label: String,
    val command: String,
    val cwd: String?,
    val startedAt: Long,
    val result: CompletableDeferred<TermuxResult>,
) {
    val running: Boolean get() = !result.isCompleted
}

/**
 * Keeps independent Termux jobs alive while this app process lives. Jobs are deliberately command-oriented rather
 * than terminal sessions: each has its own id, stdout/stderr capture, timeout and cancellation path.
 */
object TermuxJobCenter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, TermuxJob>()

    fun start(
        bridge: TermuxBridge,
        command: String,
        cwd: String?,
        stdin: String?,
        timeoutMs: Long,
        label: String,
    ): TermuxJob {
        val result = CompletableDeferred<TermuxResult>()
        val job = TermuxJob(UUID.randomUUID().toString(), label, command, cwd, System.currentTimeMillis(), result)
        jobs[job.id] = job
        scope.launch {
            try {
                result.complete(bridge.execute(command, cwd, stdin, timeoutMs, label, id = job.id))
            } catch (e: Exception) {
                result.complete(
                    TermuxResult(job.id, "", "", null, -1, e.message ?: e.toString()),
                )
            }
        }
        return job
    }

    fun get(id: String): TermuxJob? = jobs[id]

    fun list(): List<TermuxJob> = jobs.values.sortedBy { it.startedAt }

    fun cancel(bridge: TermuxBridge, id: String): Boolean {
        val job = jobs[id] ?: return false
        // The id used inside Termux is the internal execution id, which is only known to execute(); job cancellation
        // therefore uses a shell naming convention derived from the visible job id when possible and otherwise stops
        // the waiting coroutine. The bridge still enforces its own timeout for every started job.
        bridge.killJob(id)
        job.result.cancel()
        jobs.remove(id)
        return true
    }

    fun pruneFinished(olderThanMs: Long = 24 * 60 * 60 * 1000L) {
        val cutoff = System.currentTimeMillis() - olderThanMs
        jobs.values.filter { !it.running && it.startedAt < cutoff }.forEach { jobs.remove(it.id) }
    }

    fun describe(job: TermuxJob): String {
        val state = when {
            job.running -> "running"
            job.result.isCancelled -> "cancelled"
            else -> "finished"
        }
        val base = "id: ${job.id}\nstate: $state\nlabel: ${job.label}\nstarted: ${Instant.ofEpochMilli(job.startedAt)}\ncommand: ${job.command}"
        if (job.running || job.result.isCancelled) return base
        val r = runCatching { job.result.getCompleted() }.getOrNull() ?: return base
        return base + "\nexit: ${r.exitCode ?: "unknown"}" +
            (r.errmsg?.takeIf { it.isNotBlank() }?.let { "\nerror: $it" } ?: "") +
            "\nstdout:\n${r.stdout}" + "\nstderr:\n${r.stderr}"
    }
}
