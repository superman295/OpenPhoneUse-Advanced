package com.phoneuse.background

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Persistent queue and execution history for long-running background tasks.
 * Supports atomic persistence, checkpoints, pause/resume/cancel, and automatic
 * recovery of interrupted tasks after Android process termination.
 */
class BackgroundTaskStore(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val _tasks = MutableStateFlow<List<BackgroundTaskRecord>>(emptyList())
    val tasks: StateFlow<List<BackgroundTaskRecord>> = _tasks.asStateFlow()
    private var loaded = false

    suspend fun load(): List<BackgroundTaskRecord> = mutex.withLock {
        ensureLoadedLocked()
        _tasks.value
    }

    suspend fun enqueue(
        title: String,
        prompt: String,
        executionMode: TaskExecutionMode = TaskExecutionMode.HEADLESS,
        projectId: String? = null,
        maxDurationMinutes: Int = 30,
        maxTokenBudget: Int = 120_000,
    ): BackgroundTaskRecord = mutex.withLock {
        ensureLoadedLocked()
        val ts = now()
        val rec = BackgroundTaskRecord(
            id = "bg_${UUID.randomUUID().toString().take(8)}",
            title = title.trim().ifEmpty { prompt.take(48) },
            prompt = prompt.trim(),
            projectId = projectId,
            executionMode = executionMode,
            status = BackgroundTaskStatus.QUEUED,
            maxDurationMinutes = maxDurationMinutes.coerceIn(1, 240),
            maxTokenBudget = maxTokenBudget.coerceIn(10_000, 2_000_000),
            createdAtMs = ts,
            updatedAtMs = ts,
        )
        _tasks.value = (listOf(rec) + _tasks.value).take(200)
        saveLocked()
        rec
    }

    suspend fun get(taskId: String): BackgroundTaskRecord? = mutex.withLock {
        ensureLoadedLocked()
        _tasks.value.firstOrNull { it.id == taskId }
    }

    suspend fun nextRunnable(isScreenUnlocked: Boolean): BackgroundTaskRecord? = mutex.withLock {
        ensureLoadedLocked()
        _tasks.value.lastOrNull { t ->
            when (t.status) {
                BackgroundTaskStatus.QUEUED ->
                    t.executionMode == TaskExecutionMode.HEADLESS || isScreenUnlocked
                BackgroundTaskStatus.WAITING_SCREEN_UNLOCK ->
                    isScreenUnlocked
                BackgroundTaskStatus.WAITING_NETWORK -> true
                else -> false
            }
        }
    }

    suspend fun update(taskId: String, transform: (BackgroundTaskRecord) -> BackgroundTaskRecord): BackgroundTaskRecord? = mutex.withLock {
        ensureLoadedLocked()
        var updated: BackgroundTaskRecord? = null
        _tasks.value = _tasks.value.map { t ->
            if (t.id == taskId) {
                transform(t).copy(updatedAtMs = now()).also { updated = it }
            } else {
                t
            }
        }
        if (updated != null) saveLocked()
        updated
    }

    suspend fun addCheckpoint(taskId: String, stepIndex: Int, summary: String, contextSnapshot: String = "", progressPercent: Int? = null): BackgroundTaskRecord? {
        val cp = BackgroundTaskCheckpoint(stepIndex, summary, contextSnapshot.take(4000), now())
        return update(taskId) { t ->
            t.copy(
                checkpoints = (t.checkpoints + cp).takeLast(30),
                progressPercent = progressPercent?.coerceIn(0, 100) ?: t.progressPercent,
            )
        }
    }

    suspend fun pause(taskId: String): BackgroundTaskRecord? = update(taskId) { t ->
        if (t.status in setOf(BackgroundTaskStatus.QUEUED, BackgroundTaskStatus.RUNNING, BackgroundTaskStatus.WAITING_NETWORK, BackgroundTaskStatus.WAITING_SCREEN_UNLOCK)) {
            t.copy(status = BackgroundTaskStatus.PAUSED)
        } else {
            t
        }
    }

    suspend fun resume(taskId: String): BackgroundTaskRecord? = update(taskId) { t ->
        if (t.status in setOf(BackgroundTaskStatus.PAUSED, BackgroundTaskStatus.WAITING_NETWORK, BackgroundTaskStatus.WAITING_SCREEN_UNLOCK, BackgroundTaskStatus.FAILED)) {
            t.copy(status = BackgroundTaskStatus.QUEUED, lastError = null)
        } else {
            t
        }
    }

    suspend fun cancel(taskId: String): BackgroundTaskRecord? = update(taskId) { t ->
        if (t.status !in setOf(BackgroundTaskStatus.COMPLETED, BackgroundTaskStatus.CANCELLED)) {
            t.copy(status = BackgroundTaskStatus.CANCELLED)
        } else {
            t
        }
    }

    /**
     * Called on process/service startup: any task left in RUNNING state from a previous
     * process death is safely moved back to QUEUED with a recovery checkpoint.
     */
    suspend fun recoverInterruptedTasks(): Int = mutex.withLock {
        ensureLoadedLocked()
        var recovered = 0
        val ts = now()
        _tasks.value = _tasks.value.map { t ->
            if (t.status == BackgroundTaskStatus.RUNNING) {
                recovered++
                val cp = BackgroundTaskCheckpoint(
                    stepIndex = t.checkpoints.size,
                    summary = "Recovered after process interruption; re-queued safely.",
                    timestampMs = ts,
                )
                t.copy(
                    status = BackgroundTaskStatus.QUEUED,
                    checkpoints = (t.checkpoints + cp).takeLast(30),
                    updatedAtMs = ts,
                )
            } else {
                t
            }
        }
        if (recovered > 0) saveLocked()
        recovered
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    _tasks.value = json.decodeFromString<List<BackgroundTaskRecord>>(storeFile.readText())
                }
            }
            loaded = true
        }
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_tasks.value))
        tmp.renameTo(storeFile)
    }
}
