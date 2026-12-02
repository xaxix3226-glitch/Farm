package com.example.export

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.repository.JobRepository
import com.example.data.repository.ThumbnailRepository
import com.example.domain.model.Clip
import com.example.domain.model.ClipStatus
import com.example.domain.model.JobSettings
import com.example.domain.model.computeClipSettingsHash
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WhisperProvider
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ClipExportService : Service() {

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var exportJob: Job? = null

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

    @Volatile
    private var isQueuePaused = false

    private val jobRepository by lazy { JobRepository(applicationContext) }
    private val thumbnailRepository by lazy { ThumbnailRepository(applicationContext) }
    private val whisperModelManager by lazy { WhisperModelManager(applicationContext) }
    private val whisperProvider by lazy { WhisperProvider(applicationContext, whisperModelManager) }
    private val networkMonitor by lazy { com.example.util.NetworkMonitor(applicationContext) }
    private val cloudTranscriptionProvider by lazy { com.example.domain.transcription.CloudTranscriptionProvider(applicationContext, networkMonitor) }
    private val renderEngine by lazy { ClipRenderEngine(applicationContext, whisperProvider, thumbnailRepository, cloudTranscriptionProvider) }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private var batteryReceiver: BroadcastReceiver? = null

    inner class LocalBinder : Binder() {
        fun getService(): ClipExportService = this@ClipExportService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerBatteryReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                isQueuePaused = true
                updateNotification("Export paused by user", 0)
            }
            ACTION_RESUME -> {
                isQueuePaused = false
                updateNotification("Export resuming...", 0)
            }
            ACTION_CANCEL -> {
                cancelExport()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterBatteryReceiver()
        serviceScope.cancel()
        whisperProvider.releaseModelContext()
    }

    private fun registerBatteryReceiver() {
        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_BATTERY_LOW) {
                    isQueuePaused = true
                    updateNotification("Paused: Low battery. Plug in phone to resume.", 0)
                }
            }
        }
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_LOW))
    }

    private fun unregisterBatteryReceiver() {
        batteryReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (e: Exception) {
                AppErrorReporter.report("ClipExportService.unregisterBatteryReceiver", e, AppErrorSeverity.WARNING, showBanner = false)
            }
        }
        batteryReceiver = null
    }

    fun startExport(
        sourceUriString: String,
        sourceName: String,
        clips: List<Clip>,
        settings: JobSettings
    ) {
        if (clips.isEmpty()) return

        exportJob?.cancel()
        val notification = buildProgressNotification("Starting export...", 0)
        try {
            startForegroundServiceCompat(notification)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                AppErrorReporter.report("ClipExportService.startForeground", e, AppErrorSeverity.ERROR, showBanner = true)
                _exportState.value = ExportState.Error("Cannot start foreground export: ${e.message ?: "restricted"}")
                return
            }
            AppErrorReporter.report("ClipExportService.startForeground", e, AppErrorSeverity.WARNING, showBanner = true)
        }

        exportJob = serviceScope.launch {
            globalRenderMutex.withLock {
                val results = mutableListOf<ExportResult>()
                val totalClips = clips.size
                val currentJobSnapshot = jobRepository.currentJob.value
                val sourceDur = currentJobSnapshot?.sourceDurationMs ?: 0L
                val sourceW = currentJobSnapshot?.sourceWidth ?: 1920
                val sourceH = currentJobSnapshot?.sourceHeight ?: 1080
                val sourceFps = currentJobSnapshot?.sourceFrameRate ?: 30f

                try {
                    for ((clipIndex, clip) in clips.withIndex()) {
                        if (!isActive) break
                        while (isQueuePaused && isActive) {
                            delay(500)
                        }

                        val clipNum = clipIndex + 1

                        // PHASE 1: PREPARING
                        updateClipStatus(clip.id, ClipStatus.PREPARING)
                        _exportState.value = ExportState.Progress(
                            currentClipIndex = clipNum,
                            totalClips = totalClips,
                            currentClipId = clip.id,
                            currentClipTitle = clip.title,
                            phase = RenderPhase.PREPARING,
                            clipProgressPercent = 0,
                            totalProgressPercent = (clipIndex * 100) / totalClips,
                            statusMessage = "Preparing ${clip.title}..."
                        )
                        updateNotification("Preparing clip $clipNum of $totalClips: ${clip.title}", (clipIndex * 100) / totalClips)

                        whisperModelManager.selectModel(settings.captionSettings.quality)
                        val preparedClip = try {
                            renderEngine.prepareClip(
                                sourceUriString = sourceUriString,
                                sourceDurationMs = sourceDur,
                                clip = clip,
                                settings = settings,
                                sourceWidth = sourceW,
                                sourceHeight = sourceH,
                                onPhase = { phaseName, pct ->
                                    _exportState.value = ExportState.Progress(
                                        currentClipIndex = clipNum,
                                        totalClips = totalClips,
                                        currentClipId = clip.id,
                                        currentClipTitle = clip.title,
                                        phase = RenderPhase.PREPARING,
                                        clipProgressPercent = pct,
                                        totalProgressPercent = (clipIndex * 100) / totalClips,
                                        statusMessage = "$phaseName ($pct%): ${clip.title}"
                                    )
                                }
                            ).also { updateClipInRepository(it) }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Throwable) {
                            AppErrorReporter.report("ClipExportService.prepareClip", e, AppErrorSeverity.ERROR, showBanner = true)
                            val reason = e.message ?: "Transcription or preparation failed"
                            val failedClip = clip.copy(status = ClipStatus.FAILED, failureReason = reason)
                            updateClipInRepository(failedClip)
                            results.add(
                                ExportResult(
                                    clipId = failedClip.id,
                                    title = failedClip.title,
                                    durationMs = failedClip.endMs - failedClip.startMs,
                                    isSuccess = false,
                                    errorMessage = reason
                                )
                            )
                            continue
                        }

                        // PHASE 2: RENDERING (single Media3 Transformer pass per output)
                        updateClipStatus(preparedClip.id, ClipStatus.RENDERING)

                        try {
                            val renderedOutputs = renderEngine.renderClipOutputs(
                                sourceUriString = sourceUriString,
                                sourceName = sourceName,
                                clip = preparedClip,
                                settings = settings,
                                sourceWidth = sourceW,
                                sourceHeight = sourceH,
                                sourceFrameRate = sourceFps,
                                onProgress = { outputTitle, percent ->
                                    val overall = ((clipIndex * 100) + percent) / totalClips
                                    _exportState.value = ExportState.Progress(
                                        currentClipIndex = clipNum,
                                        totalClips = totalClips,
                                        currentClipId = clip.id,
                                        currentClipTitle = outputTitle,
                                        phase = RenderPhase.RENDERING,
                                        clipProgressPercent = percent,
                                        totalProgressPercent = overall,
                                        statusMessage = "Rendering $outputTitle ($percent%)"
                                    )
                                    updateNotification("Rendering clip $clipNum of $totalClips ($percent%)", overall)
                                }
                            )

                            val settingsHash = computeClipSettingsHash(preparedClip, settings)
                            val snapshotJson = try {
                                json.encodeToString(preparedClip)
                            } catch (e: Exception) {
                                AppErrorReporter.report("ClipExportService.snapshotJson", e, AppErrorSeverity.WARNING, showBanner = true)
                                null
                            }
                            val doneClip = com.example.domain.job.JobDependencyMap.stampAllCompletedHashes(
                                clip = preparedClip.copy(
                                    status = ClipStatus.DONE,
                                    failureReason = null,
                                    outputs = renderedOutputs,
                                    lastRenderedSnapshotJson = snapshotJson
                                ),
                                sourceUri = sourceUriString,
                                settings = settings
                            )
                            updateClipInRepository(doneClip)
                            results.add(
                                ExportResult(
                                    clipId = doneClip.id,
                                    title = doneClip.title,
                                    outputs = renderedOutputs,
                                    renderedSettingsHash = settingsHash,
                                    durationMs = doneClip.endMs - doneClip.startMs,
                                    isSuccess = true
                                )
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Throwable) {
                            AppErrorReporter.report("ClipExportService.renderClipOutputs", e, AppErrorSeverity.ERROR, showBanner = true)
                            val reason = e.message ?: "Render failed"
                            val failedClip = preparedClip.copy(status = ClipStatus.FAILED, failureReason = reason)
                            updateClipInRepository(failedClip)
                            results.add(
                                ExportResult(
                                    clipId = failedClip.id,
                                    title = failedClip.title,
                                    durationMs = failedClip.endMs - failedClip.startMs,
                                    isSuccess = false,
                                    errorMessage = reason
                                )
                            )
                        }
                    }

                    if (isActive) {
                        _exportState.value = ExportState.Completed(results)
                        updateNotification("Export completed! ${results.count { it.isSuccess }} clips ready.", 100)
                        if (results.all { it.isSuccess }) {
                            AppErrorReporter.resolve("ClipExportService")
                            AppErrorReporter.resolve("ClipRenderEngine")
                            AppErrorReporter.resolve("LayoutGlEffect")
                            AppErrorReporter.resolve("CaptionBitmapOverlay")
                        }
                    }
                } finally {
                    stopForeground(STOP_FOREGROUND_DETACH)
                }
            }
        }
    }

    fun updateSingleClip(
        sourceUriString: String,
        sourceName: String,
        clip: Clip,
        settings: JobSettings
    ) {
        exportJob?.cancel()
        val notification = buildProgressNotification("Re-rendering ${clip.title}...", 0)
        try {
            startForegroundServiceCompat(notification)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            AppErrorReporter.report("ClipExportService.updateSingleClip.foreground", e, AppErrorSeverity.WARNING, showBanner = true)
        }

        exportJob = serviceScope.launch {
            globalRenderMutex.withLock {
                updateClipStatus(clip.id, ClipStatus.RENDERING)

                val existingUrisByLabel = clip.outputs.associate { out ->
                    val parsed = try {
                        Uri.parse(out.uriString)
                    } catch (e: Exception) {
                        AppErrorReporter.report("ClipExportService.parseOutputUri", e, AppErrorSeverity.WARNING, showBanner = true)
                        null
                    }
                    out.label to parsed
                }

                val jobSnapshot = jobRepository.currentJob.value
                val sourceW = jobSnapshot?.sourceWidth ?: 1920
                val sourceH = jobSnapshot?.sourceHeight ?: 1080
                val sourceFps = jobSnapshot?.sourceFrameRate ?: 30f
                try {
                    val updatedOutputs = renderEngine.renderClipOutputs(
                        sourceUriString = sourceUriString,
                        sourceName = sourceName,
                        clip = clip,
                        settings = settings,
                        sourceWidth = sourceW,
                        sourceHeight = sourceH,
                        sourceFrameRate = sourceFps,
                        existingUrisByLabel = existingUrisByLabel,
                        onProgress = { _, p ->
                            _exportState.value = ExportState.Progress(
                                currentClipIndex = 1,
                                totalClips = 1,
                                currentClipId = clip.id,
                                currentClipTitle = clip.title,
                                phase = RenderPhase.RENDERING,
                                clipProgressPercent = p,
                                totalProgressPercent = p,
                                statusMessage = "Re-rendering ${clip.title} ($p%)"
                            )
                            updateNotification("Re-rendering ${clip.title} ($p%)", p)
                        }
                    )

                    val settingsHash = computeClipSettingsHash(clip, settings)
                    val snapshotJson = try {
                        json.encodeToString(clip)
                    } catch (e: Exception) {
                        AppErrorReporter.report("ClipExportService.updateSingleClip.snapshotJson", e, AppErrorSeverity.WARNING, showBanner = true)
                        null
                    }
                    val updatedClip = clip.copy(
                        status = ClipStatus.DONE,
                        failureReason = null,
                        outputs = updatedOutputs,
                        renderedSettingsHash = settingsHash,
                        lastRenderedSnapshotJson = snapshotJson
                    )
                    updateClipInRepository(updatedClip)
                    _exportState.value = ExportState.Completed(
                        listOf(
                            ExportResult(
                                clipId = clip.id,
                                title = clip.title,
                                outputs = updatedOutputs,
                                renderedSettingsHash = settingsHash,
                                durationMs = clip.endMs - clip.startMs,
                                isSuccess = true
                            )
                        )
                    )
                    updateNotification("${clip.title} updated successfully!", 100)
                    AppErrorReporter.resolve("ClipExportService")
                    AppErrorReporter.resolve("ClipRenderEngine")
                    AppErrorReporter.resolve("LayoutGlEffect")
                    AppErrorReporter.resolve("CaptionBitmapOverlay")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Throwable) {
                    AppErrorReporter.report("ClipExportService.updateSingleClip", e, AppErrorSeverity.ERROR, showBanner = true)
                    val reason = e.message ?: "Render failed"
                    updateClipStatus(clip.id, ClipStatus.FAILED, reason)
                    _exportState.value = ExportState.Error(reason)
                } finally {
                    stopForeground(STOP_FOREGROUND_DETACH)
                }
            }
        }
    }

    private fun updateClipStatus(clipId: String, status: ClipStatus, reason: String? = null) {
        val currentJob = jobRepository.currentJob.value ?: return
        val updated = currentJob.clips.map {
            if (it.id == clipId) it.copy(status = status, failureReason = reason) else it
        }
        val updatedJob = currentJob.copy(clips = updated)
        jobRepository.updateJob(updatedJob)
        serviceScope.launch {
            jobRepository.saveImmediately(updatedJob)
        }
    }

    private fun updateClipInRepository(clip: Clip) {
        val currentJob = jobRepository.currentJob.value ?: return
        val updated = currentJob.clips.map {
            if (it.id == clip.id) clip else it
        }
        val updatedJob = currentJob.copy(clips = updated)
        jobRepository.updateJob(updatedJob)
        serviceScope.launch {
            jobRepository.saveImmediately(updatedJob)
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        _exportState.value = ExportState.Cancelled
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun startForegroundServiceCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Clip Farm Export",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress of video clip export"
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildProgressNotification(text: String, progress: Int): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val pauseActionIntent = Intent(this, ClipExportService::class.java).apply {
            action = if (isQueuePaused) ACTION_RESUME else ACTION_PAUSE
        }
        val pausePendingIntent = PendingIntent.getService(
            this,
            1,
            pauseActionIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseActionTitle = if (isQueuePaused) "Resume" else "Pause"

        val cancelActionIntent = Intent(this, ClipExportService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            2,
            cancelActionIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Clip Farm")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setProgress(100, progress, false)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .addAction(0, pauseActionTitle, pausePendingIntent)
            .addAction(0, "Cancel", cancelPendingIntent)
            .build()
    }

    private fun updateNotification(text: String, progress: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildProgressNotification(text, progress))
    }

    companion object {
        const val ACTION_PAUSE = "com.example.clipfarm.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.clipfarm.ACTION_RESUME"
        const val ACTION_CANCEL = "com.example.clipfarm.ACTION_CANCEL"

        private const val CHANNEL_ID = "clip_farm_export_channel"
        private const val NOTIFICATION_ID = 2001

        /** Global process-wide render mutex ensuring ONE clip renders/prepares at a time across service & WorkManager. */
        val globalRenderMutex = Mutex()
    }
}
