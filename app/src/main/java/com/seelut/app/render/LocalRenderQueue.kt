package com.seelut.app.render

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.project.ExportImageFormat
import com.seelut.app.project.ProjectRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class RenderJobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class RenderJobKind(val label: String) {
    VIDEO_MP4("Video MP4"),
    IMAGE_JPG("JPEG Still"),
    IMAGE_PNG("PNG Still"),
    IMAGE_WEBP("WebP Still")
}

data class RenderJobRecord(
    val id: String,
    val projectName: String,
    val mediaUriString: String,
    val kind: RenderJobKind,
    val grade: ColorGradeParams,
    val status: RenderJobStatus = RenderJobStatus.QUEUED,
    val progress: Float = 0f,
    val detail: String = "Queued for local cloud render",
    val outputPath: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val isTerminal: Boolean
        get() = status == RenderJobStatus.COMPLETED || status == RenderJobStatus.FAILED || status == RenderJobStatus.CANCELLED
}

/**
 * Persistent disk-backed render queue enabling local background rendering that survives
 * task removal from Android Recent Apps.
 */
object RenderQueueManager {

    private val lock = Any()
    private val _jobs = MutableStateFlow<List<RenderJobRecord>>(emptyList())
    val jobs: StateFlow<List<RenderJobRecord>> = _jobs.asStateFlow()

    @Volatile
    private var loaded = false
    private val cancelledIds = java.util.Collections.synchronizedSet(HashSet<String>())

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            _jobs.value = readJobsLocked(context.applicationContext)
            loaded = true
        }
    }

    fun enqueueVideoRender(
        context: Context,
        projectName: String,
        mediaUri: Uri,
        grade: ColorGradeParams
    ): RenderJobRecord {
        return enqueueInternal(
            context = context.applicationContext,
            projectName = projectName,
            mediaUri = mediaUri,
            kind = RenderJobKind.VIDEO_MP4,
            grade = grade
        )
    }

    fun enqueueImageRender(
        context: Context,
        projectName: String,
        mediaUri: Uri,
        format: ExportImageFormat,
        grade: ColorGradeParams
    ): RenderJobRecord {
        val kind = when (format) {
            ExportImageFormat.JPG -> RenderJobKind.IMAGE_JPG
            ExportImageFormat.PNG -> RenderJobKind.IMAGE_PNG
            ExportImageFormat.WEBP -> RenderJobKind.IMAGE_WEBP
        }
        return enqueueInternal(
            context = context.applicationContext,
            projectName = projectName,
            mediaUri = mediaUri,
            kind = kind,
            grade = grade
        )
    }

    private fun enqueueInternal(
        context: Context,
        projectName: String,
        mediaUri: Uri,
        kind: RenderJobKind,
        grade: ColorGradeParams
    ): RenderJobRecord {
        ensureLoaded(context)
        val record = RenderJobRecord(
            id = "rnd_${UUID.randomUUID().toString().take(8)}",
            projectName = projectName.ifBlank { "SeeLUT Clip" },
            mediaUriString = mediaUri.toString(),
            kind = kind,
            grade = grade,
            status = RenderJobStatus.QUEUED,
            progress = 0f,
            detail = "Queued (${kind.label})"
        )
        synchronized(lock) {
            val next = (listOf(record) + _jobs.value).take(24)
            _jobs.value = next
            writeJobsLocked(context, next)
        }
        startServiceCompat(context)
        return record
    }

    fun requestCancel(context: Context, jobId: String) {
        ensureLoaded(context)
        cancelledIds.add(jobId)
        synchronized(lock) {
            val next = _jobs.value.map { j ->
                if (j.id == jobId && !j.isTerminal) {
                    j.copy(
                        status = RenderJobStatus.CANCELLED,
                        detail = "Cancelled by user",
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else j
            }
            _jobs.value = next
            writeJobsLocked(context, next)
        }
    }

    fun retryJob(context: Context, jobId: String) {
        ensureLoaded(context)
        cancelledIds.remove(jobId)
        var shouldStart = false
        synchronized(lock) {
            val next = _jobs.value.map { j ->
                if (j.id == jobId && (j.status == RenderJobStatus.FAILED || j.status == RenderJobStatus.CANCELLED)) {
                    shouldStart = true
                    j.copy(
                        status = RenderJobStatus.QUEUED,
                        progress = 0f,
                        detail = "Re-queued for render",
                        outputPath = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else j
            }
            _jobs.value = next
            writeJobsLocked(context, next)
        }
        if (shouldStart) startServiceCompat(context)
    }

    fun clearCompleted(context: Context) {
        ensureLoaded(context)
        synchronized(lock) {
            val next = _jobs.value.filterNot { it.isTerminal }
            _jobs.value = next
            writeJobsLocked(context, next)
        }
    }

    internal fun isCancelled(jobId: String): Boolean {
        if (jobId in cancelledIds) return true
        return _jobs.value.firstOrNull { it.id == jobId }?.status == RenderJobStatus.CANCELLED
    }

    internal fun claimNextQueuedJob(context: Context): RenderJobRecord? {
        ensureLoaded(context)
        synchronized(lock) {
            // Re-queue orphaned RUNNING jobs from unexpected OS restarts cleanly
            val normalized = _jobs.value.map {
                if (it.status == RenderJobStatus.RUNNING && it.id !in cancelledIds) {
                    it.copy(status = RenderJobStatus.QUEUED, detail = "Resuming local render...")
                } else it
            }
            val candidate = normalized.lastOrNull { it.status == RenderJobStatus.QUEUED }
            if (candidate == null) {
                _jobs.value = normalized
                writeJobsLocked(context, normalized)
                return null
            }
            val updated = candidate.copy(
                status = RenderJobStatus.RUNNING,
                detail = "Initializing shader & encoder...",
                updatedAtMs = System.currentTimeMillis()
            )
            val nextList = normalized.map { if (it.id == updated.id) updated else it }
            _jobs.value = nextList
            writeJobsLocked(context, nextList)
            return updated
        }
    }

    internal fun updateProgress(context: Context, jobId: String, progress: Float, detail: String) {
        synchronized(lock) {
            val clamped = progress.coerceIn(0f, 1f)
            val next = _jobs.value.map {
                if (it.id == jobId && !it.isTerminal) {
                    it.copy(progress = clamped, detail = detail, updatedAtMs = System.currentTimeMillis())
                } else it
            }
            _jobs.value = next
            writeJobsLocked(context, next)
        }
    }

    internal fun markCompleted(context: Context, jobId: String, outputPath: String) {
        cancelledIds.remove(jobId)
        synchronized(lock) {
            val next = _jobs.value.map {
                if (it.id == jobId) {
                    it.copy(
                        status = RenderJobStatus.COMPLETED,
                        progress = 1f,
                        detail = "Saved to $outputPath",
                        outputPath = outputPath,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else it
            }
            _jobs.value = next
            writeJobsLocked(context, next)
        }
    }

    internal fun markFailed(context: Context, jobId: String, reason: String) {
        synchronized(lock) {
            val targetStatus = if (jobId in cancelledIds) RenderJobStatus.CANCELLED else RenderJobStatus.FAILED
            val next = _jobs.value.map {
                if (it.id == jobId) {
                    it.copy(
                        status = targetStatus,
                        detail = if (targetStatus == RenderJobStatus.CANCELLED) "Cancelled" else reason,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else it
            }
            _jobs.value = next
            writeJobsLocked(context, next)
        }
    }

    internal fun markRunningAsInterrupted(context: Context, reason: String) {
        synchronized(lock) {
            val next = _jobs.value.map {
                if (it.status == RenderJobStatus.RUNNING) {
                    it.copy(status = RenderJobStatus.FAILED, detail = reason, updatedAtMs = System.currentTimeMillis())
                } else it
            }
            _jobs.value = next
            writeJobsLocked(context, next)
        }
    }

    private fun startServiceCompat(context: Context) {
        val intent = Intent(context, LocalRenderService::class.java).apply {
            action = LocalRenderService.ACTION_PROCESS_QUEUE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    private fun queueFile(context: Context): File =
        File(File(context.filesDir, "seelut_data").apply { mkdirs() }, "render_queue.json")

    private fun readJobsLocked(context: Context): List<RenderJobRecord> {
        val file = queueFile(context)
        if (!file.exists()) return emptyList()
        val repo = ProjectRepository(context)
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val statusRaw = runCatching { RenderJobStatus.valueOf(o.optString("status")) }
                        .getOrDefault(RenderJobStatus.FAILED)
                    // Recover interrupted RUNNING jobs cleanly as QUEUED so they can continue
                    val recoveredStatus = if (statusRaw == RenderJobStatus.RUNNING) RenderJobStatus.QUEUED else statusRaw
                    add(
                        RenderJobRecord(
                            id = o.getString("id"),
                            projectName = o.optString("projectName", "SeeLUT Clip"),
                            mediaUriString = o.optString("mediaUriString"),
                            kind = runCatching { RenderJobKind.valueOf(o.optString("kind")) }
                                .getOrDefault(RenderJobKind.VIDEO_MP4),
                            grade = repo.gradeFromJson(o.getJSONObject("grade")),
                            status = recoveredStatus,
                            progress = o.optDouble("progress", 0.0).toFloat(),
                            detail = o.optString("detail", ""),
                            outputPath = o.optString("outputPath").takeIf { it.isNotBlank() },
                            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    private fun writeJobsLocked(context: Context, list: List<RenderJobRecord>) {
        val repo = ProjectRepository(context)
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("projectName", r.projectName)
                put("mediaUriString", r.mediaUriString)
                put("kind", r.kind.name)
                put("grade", repo.gradeToJson(r.grade))
                put("status", r.status.name)
                put("progress", r.progress.toDouble())
                put("detail", r.detail)
                put("outputPath", r.outputPath ?: "")
                put("createdAtMs", r.createdAtMs)
                put("updatedAtMs", r.updatedAtMs)
            })
        }
        queueFile(context).writeText(arr.toString(2))
    }
}
