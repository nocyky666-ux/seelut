package com.seelut.app.render

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.seelut.app.MainActivity
import com.seelut.app.R
import com.seelut.app.audio.CameraSoundEngine
import com.seelut.app.color.BuiltInLuts
import com.seelut.app.color.GlesColorRenderer
import com.seelut.app.project.ExportImageFormat
import com.seelut.app.project.MediaExporter
import com.seelut.app.project.ProjectRepository
import com.seelut.app.video.VideoEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class RenderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == LocalRenderService.ACTION_CANCEL_JOB) {
            val jobId = intent.getStringExtra(LocalRenderService.EXTRA_JOB_ID) ?: return
            RenderQueueManager.requestCancel(context.applicationContext, jobId)
        }
    }
}

/**
 * Local Foreground Render Engine service with persistent progress notifications.
 * Configured with android:stopWithTask="false" so video & still renders keep executing cleanly
 * even after the user clears MainActivity from Android Recent Apps.
 */
class LocalRenderService : Service() {

    companion object {
        const val ACTION_PROCESS_QUEUE = "com.seelut.app.action.PROCESS_RENDER_QUEUE"
        const val ACTION_CANCEL_JOB = "com.seelut.app.action.CANCEL_RENDER_JOB"
        const val EXTRA_JOB_ID = "extra_render_job_id"

        private const val CHANNEL_PROGRESS_ID = "seelut_render_progress"
        private const val CHANNEL_COMPLETE_ID = "seelut_render_complete"
        private const val NOTIF_PROGRESS_ID = 7101
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var workerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var activeJobId: String? = null
    @Volatile
    private var lastNotifUpdateMs: Long = 0L
    @Volatile
    private var lastNotifPercent: Int = -1

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        RenderQueueManager.ensureLoaded(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_JOB) {
            val id = intent.getStringExtra(EXTRA_JOB_ID)
            if (id != null) RenderQueueManager.requestCancel(applicationContext, id)
        }

        val initialNotif = buildProgressNotification(
            jobId = activeJobId ?: "queue",
            title = "SeeLUT Local Render Engine",
            detail = "Preparing GPU color pipeline...",
            progressPct = 0,
            indeterminate = true
        )
        startForegroundCompat(initialNotif)
        ensureWorkerRunning()
        return START_REDELIVER_INTENT
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Intentionally continue background rendering while foreground notification remains visible.
        val active = RenderQueueManager.jobs.value.firstOrNull { it.status == RenderJobStatus.RUNNING }
        if (active != null) {
            updateProgressNotification(
                jobId = active.id,
                title = "Rendering in Background • ${active.projectName}",
                detail = active.detail,
                progressPct = (active.progress * 100f).roundToInt(),
                force = true
            )
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        RenderQueueManager.markRunningAsInterrupted(
            applicationContext,
            "Paused by Android media-processing limit — tap Retry to resume"
        )
        stopRenderWorkerAndService()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopRenderWorkerAndService(callStopSelf = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureWorkerRunning() {
        if (workerJob?.isActive == true) return
        workerJob = serviceScope.launch {
            acquireWakeLockSafe()
            val renderer = GlesColorRenderer(applicationContext)
            try {
                while (true) {
                    val job = RenderQueueManager.claimNextQueuedJob(applicationContext) ?: break
                    activeJobId = job.id
                    lastNotifPercent = -1
                    executeJob(job, renderer)
                }
            } finally {
                activeJobId = null
                runCatching { renderer.release() }
                releaseWakeLockSafe()
                stopRenderWorkerAndService()
            }
        }
    }

    private fun executeJob(job: RenderJobRecord, renderer: GlesColorRenderer) {
        val repo = ProjectRepository(applicationContext)
        val allLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
        val lut1 = allLuts.firstOrNull { it.id == job.grade.lutId }
        val lut2 = if (job.grade.lutStackEnabled) allLuts.firstOrNull { it.id == job.grade.lut2Id } else null
        val uri = Uri.parse(job.mediaUriString)

        updateProgressNotification(
            jobId = job.id,
            title = "Rendering ${job.projectName}",
            detail = "Running Rust + GPU shader pipeline (${job.kind.label})...",
            progressPct = 0,
            force = true
        )

        val result = when (job.kind) {
            RenderJobKind.VIDEO_MP4 -> VideoEngine.exportGradedMp4(
                context = applicationContext,
                uri = uri,
                renderer = renderer,
                params = job.grade,
                lut = lut1,
                lut2 = lut2,
                lutsMap = allLuts.associateBy { it.id },
                isCancelled = { RenderQueueManager.isCancelled(job.id) },
                onProgress = { p ->
                    val pct = (p * 100f).roundToInt().coerceIn(0, 100)
                    val nodeTag = if (job.grade.nodeWorkflow.enabled) {
                        "${job.grade.nodeWorkflow.nodes.size} nodes • "
                    } else ""
                    val msg = "${nodeTag}Encoding MP4 ($pct%)"
                    RenderQueueManager.updateProgress(applicationContext, job.id, p, msg)
                    updateProgressNotification(
                        jobId = job.id,
                        title = "Rendering ${job.projectName}",
                        detail = msg,
                        progressPct = pct,
                        force = false
                    )
                }
            )
            else -> runCatching {
                RenderQueueManager.updateProgress(applicationContext, job.id, 0.25f, "Loading full-resolution image...")
                updateProgressNotification(job.id, "Rendering ${job.projectName}", "Loading source pixels...", 25, true)
                val full = MediaExporter.loadUserBitmap(applicationContext, uri, maxDim = 0)
                    ?: error("Source photo unavailable")
                if (RenderQueueManager.isCancelled(job.id)) error("Cancelled")

                RenderQueueManager.updateProgress(applicationContext, job.id, 0.65f, "Evaluating GLES color pipeline...")
                updateProgressNotification(job.id, "Rendering ${job.projectName}", "Applying GPU LUT & node graph...", 65, true)
                val graded = renderer.renderSync(
                    source = full,
                    params = job.grade,
                    lut = lut1,
                    splitBeforeX = -1f,
                    includeMaskOverlay = false,
                    lut2 = lut2,
                    lutsMap = allLuts.associateBy { it.id }
                )
                if (graded !== full && !full.isRecycled) full.recycle()

                val fmt = when (job.kind) {
                    RenderJobKind.IMAGE_PNG -> ExportImageFormat.PNG
                    RenderJobKind.IMAGE_WEBP -> ExportImageFormat.WEBP
                    else -> ExportImageFormat.JPG
                }
                val saved = MediaExporter.saveImageToGallery(applicationContext, graded, fmt, "SeeLUT").getOrThrow()
                if (!graded.isRecycled) graded.recycle()
                saved
            }
        }

        result.fold(
            onSuccess = { outPath ->
                RenderQueueManager.markCompleted(applicationContext, job.id, outPath)
                CameraSoundEngine.playShutterSnap()
                postCompletionNotification(
                    jobId = job.id,
                    title = "Render Complete • ${job.projectName}",
                    body = "Saved locally to $outPath"
                )
            },
            onFailure = { err ->
                val reason = err.message ?: "Render error"
                RenderQueueManager.markFailed(applicationContext, job.id, reason)
                if (!RenderQueueManager.isCancelled(job.id)) {
                    postCompletionNotification(
                        jobId = job.id,
                        title = "Render Failed • ${job.projectName}",
                        body = reason
                    )
                }
            }
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 35) {
            startForeground(NOTIF_PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_PROGRESS_ID, notification)
        }
    }

    private fun updateProgressNotification(
        jobId: String,
        title: String,
        detail: String,
        progressPct: Int,
        force: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (!force && progressPct == lastNotifPercent && (now - lastNotifUpdateMs) < 400L) return
        if (!force && (now - lastNotifUpdateMs) < 280L) return
        lastNotifUpdateMs = now
        lastNotifPercent = progressPct
        notifyIfPermitted(
            NOTIF_PROGRESS_ID,
            buildProgressNotification(jobId, title, detail, progressPct, indeterminate = false)
        )
    }

    private fun buildProgressNotification(
        jobId: String,
        title: String,
        detail: String,
        progressPct: Int,
        indeterminate: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getBroadcast(
            this,
            jobId.hashCode(),
            Intent(this, RenderActionReceiver::class.java).apply {
                action = ACTION_CANCEL_JOB
                putExtra(EXTRA_JOB_ID, jobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_export)
            .setContentTitle(title)
            .setContentText(detail)
            .setSubText("Local Background Engine")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, progressPct.coerceIn(0, 100), indeterminate)
            .setContentIntent(openAppIntent)
            .addAction(0, "Cancel", cancelIntent)
            .build()
    }

    private fun postCompletionNotification(jobId: String, title: String, body: String) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            jobId.hashCode(),
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_COMPLETE_ID)
            .setSmallIcon(R.drawable.ic_check)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent)
            .build()
        notifyIfPermitted(7200 + (jobId.hashCode() and 0xFF), notif)
    }

    private fun notifyIfPermitted(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(id, notification)
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val progChannel = NotificationChannel(
                CHANNEL_PROGRESS_ID,
                "Background Video & Photo Render",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows real-time progress for local background exports even when app is closed."
                setShowBadge(false)
            }
            val doneChannel = NotificationChannel(
                CHANNEL_COMPLETE_ID,
                "Completed Exports",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when background grading and MP4 encoding finishes."
            }
            nm.createNotificationChannel(progChannel)
            nm.createNotificationChannel(doneChannel)
        }
    }

    private fun acquireWakeLockSafe() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SeeLUT:LocalRenderWorker").apply {
            setReferenceCounted(false)
            acquire(30 * 60 * 1000L)
        }
    }

    private fun releaseWakeLockSafe() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun stopRenderWorkerAndService(callStopSelf: Boolean = true) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        releaseWakeLockSafe()
        if (callStopSelf) stopSelf()
    }
}
