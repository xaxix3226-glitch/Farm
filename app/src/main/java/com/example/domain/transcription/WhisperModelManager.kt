package com.example.domain.transcription

import android.app.ActivityManager
import android.content.Context
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class WhisperModelInfo(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val estimatedSizeBytes: Long,
    val speedNote: String,
    val sha256Hex: String? = null,
    val legacyFileName: String? = null
)

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(val progressFraction: Float, val bytesDownloaded: Long, val totalBytes: Long) : ModelDownloadState
    data object Verifying : ModelDownloadState
    data object Ready : ModelDownloadState
    data class Error(val message: String, val canRetry: Boolean = true) : ModelDownloadState
}

class WhisperModelManager(private val context: Context) {

    // Multilingual q5_1 quantized GGML models keep peak RAM low (targeting 4–6 GB devices)
    // while supporting Auto-detect and all supported languages.
    val modelFast = WhisperModelInfo(
        id = "fast",
        displayName = "Fast (Tiny q5_1)",
        fileName = "ggml-tiny-q5_1.bin",
        legacyFileName = "ggml-tiny.en-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
        estimatedSizeBytes = 32_200_000L,
        speedNote = "~4x faster than real-time on 4–6 GB RAM phones. Best speed with solid accuracy."
    )

    val modelAccurate = WhisperModelInfo(
        id = "accurate",
        displayName = "Accurate (Base q5_1)",
        fileName = "ggml-base-q5_1.bin",
        legacyFileName = "ggml-base.en-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        estimatedSizeBytes = 59_700_000L,
        speedNote = "Higher accuracy on background noise & accents. Recommended for >6 GB RAM devices."
    )

    val modelBest = WhisperModelInfo(
        id = "best",
        displayName = "Best (Small q5_1)",
        fileName = "ggml-small-q5_1.bin",
        legacyFileName = "ggml-small.en-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin",
        estimatedSizeBytes = 190_000_000L,
        speedNote = "Maximum multilingual transcription accuracy. Offered on >=6 GB RAM devices."
    )

    fun getDeviceRamGb(): Double {
        return try {
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager.getMemoryInfo(memInfo)
            memInfo.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
        } catch (e: Exception) {
            AppErrorReporter.report("WhisperModelManager.getDeviceRamGb", e, AppErrorSeverity.WARNING, showBanner = false)
            4.0
        }
    }

    val availableModels: List<WhisperModelInfo>
        get() {
            val ram = getDeviceRamGb()
            return if (ram >= 5.5) {
                listOf(modelFast, modelAccurate, modelBest)
            } else {
                listOf(modelFast, modelAccurate)
            }
        }

    private val modelsDir = File(context.filesDir, "whisper_models").apply { mkdirs() }

    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    private val _downloadingModelId = MutableStateFlow<String?>(null)
    val downloadingModelId: StateFlow<String?> = _downloadingModelId.asStateFlow()

    private val _selectedModelId = MutableStateFlow(determineDefaultModelId())
    val selectedModelId: StateFlow<String> = _selectedModelId.asStateFlow()

    private val _downloadedModelIds = MutableStateFlow(scanDownloadedModelIds())
    val downloadedModelIds: StateFlow<Set<String>> = _downloadedModelIds.asStateFlow()

    private fun resolveExistingModelFile(model: WhisperModelInfo): File {
        val primary = File(modelsDir, model.fileName)
        if (primary.exists() && primary.length() > 1024) return primary
        val legacy = model.legacyFileName?.let { File(modelsDir, it) }
        if (legacy != null && legacy.exists() && legacy.length() > 1024) return legacy
        return primary
    }

    private fun scanDownloadedModelIds(): Set<String> {
        return listOf(modelFast, modelAccurate, modelBest)
            .filter { model ->
                val file = resolveExistingModelFile(model)
                file.exists() && file.length() > 1024
            }
            .map { it.id }
            .toSet()
    }

    fun refreshDownloadedModels() {
        _downloadedModelIds.value = scanDownloadedModelIds()
    }

    /**
     * Defaults to the fastest quantized model (`fast` / Tiny q5_1) on low-end 4–6 GB RAM devices
     * so on-device transcription runs reliably without OOM or UI sluggishness.
     */
    fun determineDefaultModelId(): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true
        val totalRamGb = getDeviceRamGb()
        return if (!isLowRam && totalRamGb > 6.5) modelAccurate.id else modelFast.id
    }

    fun unloadModel() {
        _downloadState.value = ModelDownloadState.Idle
        _downloadingModelId.value = null
    }

    fun selectModel(modelId: String) {
        _selectedModelId.value = modelId
        refreshDownloadedModels()
        val file = getModelFile(modelId)
        if (_downloadingModelId.value == null) {
            if (file.exists() && file.length() > 1024) {
                _downloadState.value = ModelDownloadState.Ready
            } else {
                _downloadState.value = ModelDownloadState.Idle
            }
        }
    }

    fun getModelFile(modelId: String): File {
        val model = listOf(modelFast, modelAccurate, modelBest).find { it.id == modelId } ?: modelFast
        return resolveExistingModelFile(model)
    }

    fun isModelDownloaded(modelId: String): Boolean {
        val file = getModelFile(modelId)
        return file.exists() && file.length() > 1024
    }

    fun getModelSizeBytes(modelId: String): Long {
        val file = getModelFile(modelId)
        return if (file.exists()) file.length() else 0L
    }

    fun deleteModel(modelId: String): Boolean {
        val model = listOf(modelFast, modelAccurate, modelBest).find { it.id == modelId } ?: modelFast
        val primary = File(modelsDir, model.fileName)
        val legacy = model.legacyFileName?.let { File(modelsDir, it) }
        val deletedPrimary = if (primary.exists()) primary.delete() else true
        val deletedLegacy = if (legacy != null && legacy.exists()) legacy.delete() else true
        val deleted = deletedPrimary && deletedLegacy
        refreshDownloadedModels()
        if (_selectedModelId.value == modelId || _downloadingModelId.value == modelId) {
            _downloadState.value = ModelDownloadState.Idle
        }
        return deleted
    }

    private val networkMonitor = com.example.util.NetworkMonitor(context)

    fun isConnectedToWifi(): Boolean = networkMonitor.isWifi()

    fun isOnline(): Boolean = networkMonitor.isOnline()

    fun isCellular(): Boolean = networkMonitor.isCellular()

    suspend fun downloadModel(modelId: String, allowMobileData: Boolean = true) = withContext(Dispatchers.IO) {
        val model = listOf(modelFast, modelAccurate, modelBest).find { it.id == modelId } ?: modelFast
        val targetFile = File(modelsDir, model.fileName)
        val partFile = File(modelsDir, "${model.fileName}.part")

        _downloadingModelId.value = model.id

        if (targetFile.exists() && targetFile.length() >= model.estimatedSizeBytes * 0.9) {
            refreshDownloadedModels()
            _downloadState.value = ModelDownloadState.Ready
            _downloadingModelId.value = null
            return@withContext
        }

        val networkBlockReason = networkMonitor.checkOnlineAllowed(
            allowMobileData = allowMobileData,
            actionLabel = "downloading speech model"
        )
        if (networkBlockReason != null) {
            _downloadState.value = ModelDownloadState.Error(networkBlockReason, canRetry = true)
            _downloadingModelId.value = null
            return@withContext
        }

        val usableSpace = context.filesDir.usableSpace
        val requiredSpace = model.estimatedSizeBytes + 40_000_000L
        if (usableSpace < requiredSpace) {
            _downloadState.value = ModelDownloadState.Error(
                "Insufficient storage. Need at least ${(requiredSpace / (1024 * 1024))} MB free.",
                canRetry = false
            )
            _downloadingModelId.value = null
            return@withContext
        }

        var downloadedBytes = if (partFile.exists()) partFile.length() else 0L
        var connection: HttpURLConnection? = null
        var inputStream: InputStream? = null
        var outputStream: FileOutputStream? = null

        try {
            val url = URL(model.downloadUrl)
            connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 20000

            if (downloadedBytes > 0) {
                connection.setRequestProperty("Range", "bytes=$downloadedBytes-")
            }

            val responseCode = connection.responseCode
            val isPartial = responseCode == HttpURLConnection.HTTP_PARTIAL
            val isOk = responseCode == HttpURLConnection.HTTP_OK

            if (!isOk && !isPartial) {
                _downloadState.value = ModelDownloadState.Error("Server returned code $responseCode. Check your internet connection.")
                return@withContext
            }

            val totalBytes = if (isPartial) {
                downloadedBytes + connection.contentLengthLong
            } else {
                downloadedBytes = 0L
                connection.contentLengthLong
            }

            inputStream = connection.inputStream
            outputStream = FileOutputStream(partFile, isPartial)

            val buffer = ByteArray(8192)
            var bytesRead: Int

            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                outputStream.write(buffer, 0, bytesRead)
                downloadedBytes += bytesRead

                val fraction = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0.5f
                _downloadState.value = ModelDownloadState.Downloading(fraction, downloadedBytes, totalBytes)
            }

            outputStream.flush()
            outputStream.close()
            outputStream = null

            _downloadState.value = ModelDownloadState.Verifying

            if (model.sha256Hex != null) {
                val computedHash = calculateSha256(partFile)
                if (!computedHash.equals(model.sha256Hex, ignoreCase = true)) {
                    partFile.delete()
                    _downloadState.value = ModelDownloadState.Error("Downloaded model checksum mismatch. Corrupted file, please retry.")
                    return@withContext
                }
            }

            if (partFile.renameTo(targetFile)) {
                refreshDownloadedModels()
                _downloadState.value = ModelDownloadState.Ready
                _downloadingModelId.value = null
            } else {
                _downloadState.value = ModelDownloadState.Error("Failed to finalize model file in app storage.")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("WhisperModelManager.downloadModel", e, AppErrorSeverity.ERROR, showBanner = true)
            _downloadState.value = ModelDownloadState.Error(e.localizedMessage ?: "Network error downloading model")
        } finally {
            try {
                outputStream?.close()
            } catch (e: Exception) {
                AppErrorReporter.report("WhisperModelManager.closeOutputStream", e, AppErrorSeverity.WARNING, showBanner = false)
            }
            try {
                inputStream?.close()
            } catch (e: Exception) {
                AppErrorReporter.report("WhisperModelManager.closeInputStream", e, AppErrorSeverity.WARNING, showBanner = false)
            }
            connection?.disconnect()
            _downloadingModelId.value = null
        }
    }

    private fun calculateSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { fis ->
            val buf = ByteArray(8192)
            var n: Int
            while (fis.read(buf).also { n = it } != -1) {
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
