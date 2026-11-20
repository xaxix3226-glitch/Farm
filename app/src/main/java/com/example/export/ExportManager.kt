package com.example.export

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.IBinder
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ExportManager(private val context: Context) {

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

    private var exportService: ClipExportService? = null
    private var isBound = false
    private val scope = CoroutineScope(Dispatchers.Main)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? ClipExportService.LocalBinder ?: return
            exportService = binder.getService()
            isBound = true

            // Forward state from service
            scope.launch {
                exportService?.exportState?.collect { state ->
                    _exportState.value = state
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            exportService = null
            isBound = false
        }
    }

    init {
        bindExportService()
    }

    private fun bindExportService() {
        val intent = Intent(context, ClipExportService::class.java)
        context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    fun startExport(
        sourceUriString: String,
        sourceName: String,
        clips: List<Clip>,
        settings: JobSettings
    ) {
        val intent = Intent(context, ClipExportService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }

        if (isBound && exportService != null) {
            exportService?.startExport(sourceUriString, sourceName, clips, settings)
        } else {
            // Bind if not bound yet and retry
            bindExportService()
            scope.launch {
                var retries = 5
                while (retries > 0 && exportService == null) {
                    kotlinx.coroutines.delay(100)
                    retries--
                }
                exportService?.startExport(sourceUriString, sourceName, clips, settings)
            }
        }
    }

    fun updateSingleClip(
        sourceUriString: String,
        sourceName: String,
        clip: Clip,
        settings: JobSettings
    ) {
        val intent = Intent(context, ClipExportService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }

        if (isBound && exportService != null) {
            exportService?.updateSingleClip(sourceUriString, sourceName, clip, settings)
        } else {
            bindExportService()
            scope.launch {
                var retries = 5
                while (retries > 0 && exportService == null) {
                    kotlinx.coroutines.delay(100)
                    retries--
                }
                exportService?.updateSingleClip(sourceUriString, sourceName, clip, settings)
            }
        }
    }

    fun cancelExport() {
        exportService?.cancelExport()
        _exportState.value = ExportState.Cancelled
    }

    fun resetExportState() {
        _exportState.value = ExportState.Idle
    }

    fun is1440pEncoderSupported(): Boolean {
        try {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            for (info in codecList.codecInfos) {
                if (!info.isEncoder) continue
                for (type in info.supportedTypes) {
                    if (type.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) ||
                        type.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                    ) {
                        val caps = info.getCapabilitiesForType(type)?.videoCapabilities
                        if (caps != null && (caps.isSizeSupported(1440, 2560) || caps.isSizeSupported(2560, 1440))) {
                            return true
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppErrorReporter.report("ExportManager.is1440pEncoderSupported", e, AppErrorSeverity.WARNING, showBanner = false)
        }
        return false
    }

    fun release() {
        if (isBound) {
            try {
                context.unbindService(serviceConnection)
            } catch (e: Exception) {
                AppErrorReporter.report("ExportManager.release", e, AppErrorSeverity.WARNING, showBanner = false)
            }
            isBound = false
        }
    }
}
