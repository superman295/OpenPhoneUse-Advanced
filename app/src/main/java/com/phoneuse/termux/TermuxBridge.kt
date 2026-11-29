package com.phoneuse.termux

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** The completed execution reported by Termux through its RUN_COMMAND pending-intent result. */
data class TermuxResult(
    val id: String,
    val stdout: String,
    val stderr: String,
    val exitCode: Int?,
    val err: Int,
    val errmsg: String?,
    val timedOut: Boolean = false,
)

class TermuxException(message: String) : Exception(message)

/** Completion callbacks for [TermuxResultReceiver]; keyed by the execution id created by [TermuxBridge]. */
internal object TermuxResultBus {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<TermuxResult>>()

    fun register(id: String): CompletableDeferred<TermuxResult> {
        val deferred = CompletableDeferred<TermuxResult>()
        pending[id] = deferred
        return deferred
    }

    fun complete(id: String, result: TermuxResult) {
        pending.remove(id)?.complete(result)
    }

    fun discard(id: String) {
        pending.remove(id)?.cancel()
    }

    fun has(id: String): Boolean = pending.containsKey(id)
}

/**
 * Direct bridge to Termux's documented RUN_COMMAND service. It uses no root and no visual automation: commands are
 * sent to `com.termux.app.RunCommandService`, and stdout/stderr/exit status return through a mutable PendingIntent
 * owned by this app. Commands themselves still run with Termux's ordinary Android app permissions.
 */
class TermuxBridge(private val context: Context) {
    fun installed(): Boolean = try {
        context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun permissionGranted(): Boolean =
        context.checkSelfPermission(RUN_COMMAND_PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun availability(): String = when {
        !installed() -> "Termux is not installed. Install Termux, open it once, then grant OpenPhoneUse the Run Command permission."
        !permissionGranted() -> "Termux Run Command permission is not granted. Android does not show a runtime prompt for it: open Android Settings > Apps > OpenPhoneUse Advanced > Permissions > Additional permissions and enable Run commands in Termux environment. Open Termux once and set allow-external-apps=true in ~/.termux/termux.properties."
        else -> "ready"
    }

    /**
     * Runs [command] in Termux and waits at most [timeoutMs]. On timeout the shell process is killed and the result
     * is marked timed out when Termux is able to report it. [cwd] is passed through to Termux; it must be a directory
     * Termux itself may access.
     */
    suspend fun execute(
        command: String,
        cwd: String? = null,
        stdin: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        label: String = "OpenPhoneUse command",
        id: String = UUID.randomUUID().toString(),
    ): TermuxResult {
        if (command.isBlank()) throw TermuxException("command is empty")
        val state = availability()
        if (state != "ready") throw TermuxException(state)
        if (timeoutMs < 1_000) throw TermuxException("timeout must be at least 1 second")

        val deferred = TermuxResultBus.register(id)
        try {
            sendExecution(id, command, cwd, stdin, label)
        } catch (e: Exception) {
            TermuxResultBus.discard(id)
            throw TermuxException("could not start the command in Termux: ${e.message}")
        }

        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            killJob(id)
            val afterKill = withTimeoutOrNull(KILL_WAIT_MS) { deferred.await() }
            afterKill?.copy(timedOut = true) ?: TermuxResult(
                id = id,
                stdout = "",
                stderr = "",
                exitCode = null,
                err = -1,
                errmsg = "timed out after ${timeoutMs / 1000} seconds; the Termux process was asked to stop",
                timedOut = true,
            )
        } catch (e: CancellationException) {
            killJob(id)
            throw e
        } finally {
            if (TermuxResultBus.has(id)) TermuxResultBus.discard(id)
        }
    }

    /** Best-effort termination of the shell whose pid file belongs to [jobId]; child processes may be outside Android's control. */
    fun killJob(jobId: String) {
        if (!installed() || !permissionGranted()) return
        val script = "if [ -f \"${'$'}HOME/.openphoneuse/$jobId.pid\" ]; then kill -TERM ${'$'}(cat \"${'$'}HOME/.openphoneuse/$jobId.pid\") 2>/dev/null; fi"
        runCatching {
            context.startService(baseIntent(script, null, null, "OpenPhoneUse cancellation").apply {
                putExtra(EXTRA_SESSION_ACTION, SESSION_ACTION_NO_OPEN)
            })
        }
    }

    private fun sendExecution(id: String, command: String, cwd: String?, stdin: String?, label: String) {
        val encoded = java.util.Base64.getEncoder().encodeToString(command.toByteArray(Charsets.UTF_8))
        // The outer shell writes its own pid, then execs the decoded user script in the same process. The pid file
        // therefore names the process to terminate on timeout/cancel without exposing the command to shell expansion.
        val script = "mkdir -p \"${'$'}HOME/.openphoneuse\"; " +
            "printf '%s' '$encoded' | base64 -d > \"${'$'}HOME/.openphoneuse/$id.cmd\"; " +
            "echo ${'$'}${'$'} > \"${'$'}HOME/.openphoneuse/$id.pid\"; " +
            "exec /data/data/com.termux/files/usr/bin/sh \"${'$'}HOME/.openphoneuse/$id.cmd\""
        val callback = Intent(context, TermuxResultReceiver::class.java).apply {
            action = TermuxResultReceiver.ACTION_RESULT
            putExtra(TermuxResultReceiver.EXTRA_JOB_ID, id)
        }
        val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) android.app.PendingIntent.FLAG_MUTABLE else 0
        val pending = android.app.PendingIntent.getBroadcast(context, id.hashCode(), callback, flags)
        context.startService(baseIntent(script, cwd, stdin, label).apply {
            putExtra(EXTRA_PENDING_INTENT, pending)
            putExtra(EXTRA_SESSION_ACTION, SESSION_ACTION_NO_OPEN)
        })
    }

    private fun baseIntent(shellScript: String, cwd: String?, stdin: String?, label: String): Intent =
        Intent(ACTION_RUN_COMMAND).apply {
            setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
            putExtra(EXTRA_COMMAND_PATH, TERMUX_SHELL)
            putExtra(EXTRA_ARGUMENTS, arrayOf("-lc", shellScript))
            putExtra(EXTRA_WORKDIR, cwd ?: TERMUX_HOME)
            putExtra(EXTRA_RUNNER, RUNNER_APP_SHELL)
            putExtra(EXTRA_BACKGROUND, true)
            putExtra(EXTRA_COMMAND_LABEL, label)
            putExtra(EXTRA_COMMAND_DESCRIPTION, "Command started by OpenPhoneUse Advanced")
            stdin?.let { putExtra(EXTRA_STDIN, it) }
        }

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
        const val DEFAULT_TIMEOUT_MS = 120_000L
        const val MAX_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        private const val KILL_WAIT_MS = 5_000L

        private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        private const val EXTRA_STDIN = "com.termux.RUN_COMMAND_STDIN"
        private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        private const val EXTRA_RUNNER = "com.termux.RUN_COMMAND_RUNNER"
        private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        private const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
        private const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_COMMAND_DESCRIPTION"
        private const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
        private const val RUNNER_APP_SHELL = "app-shell"
        private const val TERMUX_SHELL = "/data/data/com.termux/files/usr/bin/sh"
        private const val TERMUX_HOME = "/data/data/com.termux/files/home"
        private const val SESSION_ACTION_NO_OPEN = 3
    }
}

/** Receiver for Termux execution results. It is explicitly addressed by the PendingIntent and not exported. */
class TermuxResultReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULT) return
        val id = intent.getStringExtra(EXTRA_JOB_ID) ?: return
        val bundle: Bundle? = intent.getBundleExtra(RESULT_BUNDLE)
        val result = TermuxResult(
            id = id,
            stdout = bundle?.getString(RESULT_STDOUT).orEmpty(),
            stderr = bundle?.getString(RESULT_STDERR).orEmpty(),
            exitCode = if (bundle?.containsKey(RESULT_EXIT_CODE) == true) bundle.getInt(RESULT_EXIT_CODE) else null,
            err = bundle?.getInt(RESULT_ERR, 0) ?: 0,
            errmsg = bundle?.getString(RESULT_ERRMSG),
        )
        TermuxResultBus.complete(id, result)
    }

    companion object {
        const val ACTION_RESULT = "com.phoneuse.termux.RESULT"
        const val EXTRA_JOB_ID = "com.phoneuse.termux.JOB_ID"
        private const val RESULT_BUNDLE = "result"
        private const val RESULT_STDOUT = "stdout"
        private const val RESULT_STDERR = "stderr"
        private const val RESULT_EXIT_CODE = "exitCode"
        private const val RESULT_ERR = "err"
        private const val RESULT_ERRMSG = "errmsg"
    }
}
