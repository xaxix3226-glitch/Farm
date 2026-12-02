package com.example.domain.transcription

import android.app.ActivityManager
import android.content.Context
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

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
            AppErrorReporter.report("WhisperModelManager.getDeviceRamGb", e, AppErrorSeverity.WARNING, showBanner = true)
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

    private val downloadMutex = Mutex()
    private val activeDownloadLock = Any()

    internal var connectionFactory: (String) -> HttpURLConnection = { urlString ->
        URL(urlString).openConnection() as HttpURLConnection
    }

    private val _downloadStates = MutableStateFlow<Map<String, ModelDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, ModelDownloadState>> = _downloadStates.asStateFlow()

    private val _activeDownloadIds = MutableStateFlow<Set<String>>(emptySet())
    val activeDownloadIds: StateFlow<Set<String>> = _activeDownloadIds.asStateFlow()

    private val _selectedModelId = MutableStateFlow(determineDefaultModelId())
    val selectedModelId: StateFlow<String> = _selectedModelId.asStateFlow()

    private val _downloadedModelIds = MutableStateFlow(scanDownloadedModelIds())
    val downloadedModelIds: StateFlow<Set<String>> = _downloadedModelIds.asStateFlow()

    fun findModel(modelId: String): WhisperModelInfo =
        listOf(modelFast, modelAccurate, modelBest).find { it.id == modelId } ?: modelFast

    fun isModelSizeValid(sizeBytes: Long, estimatedSizeBytes: Long): Boolean {
        val minBytes = (estimatedSizeBytes * 0.90).toLong()
        val maxBytes = (estimatedSizeBytes * 1.10).toLong()
        return sizeBytes in minBytes..maxBytes
    }

    fun isModelFileValid(modelId: String, file: File): Boolean {
        val model = findModel(modelId)
        val valid = validateOrDeleteFile(file, model)
        if (!valid && _downloadedModelIds.value.contains(model.id)) {
            _downloadedModelIds.value = _downloadedModelIds.value - model.id
        }
        return valid
    }

    private fun validateOrDeleteFile(file: File, model: WhisperModelInfo): Boolean {
        if (!file.exists()) return false
        if (isModelSizeValid(file.length(), model.estimatedSizeBytes)) return true
        file.delete()
        AppErrorReporter.resolve("WhisperModelManager")
        AppErrorReporter.resolve("WhisperProvider")
        return false
    }

    private fun updateModelState(modelId: String, state: ModelDownloadState) {
        synchronized(activeDownloadLock) {
            _downloadStates.value = _downloadStates.value + (modelId to state)
        }
    }

    private fun resolveExistingModelFile(model: WhisperModelInfo): File {
        val primary = File(modelsDir, model.fileName)
        if (validateOrDeleteFile(primary, model)) return primary
        val legacy = model.legacyFileName?.let { File(modelsDir, it) }
        if (legacy != null && validateOrDeleteFile(legacy, model)) return legacy
        return primary
    }

    private fun scanDownloadedModelIds(): Set<String> {
        return listOf(modelFast, modelAccurate, modelBest)
            .filter { model ->
                val file = resolveExistingModelFile(model)
                validateOrDeleteFile(file, model)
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
        synchronized(activeDownloadLock) {
            val active = _activeDownloadIds.value
            _downloadStates.value = _downloadStates.value.filterKeys { it in active }
        }
    }

    fun selectModel(modelId: String) {
        _selectedModelId.value = modelId
        refreshDownloadedModels()
        val isValid = isModelDownloaded(modelId)
        synchronized(activeDownloadLock) {
            val current = _downloadStates.value[modelId]
            if (current !is ModelDownloadState.Downloading &&
                current !is ModelDownloadState.Verifying &&
                current !is ModelDownloadState.Error
            ) {
                _downloadStates.value = _downloadStates.value + (
                    modelId to if (isValid) ModelDownloadState.Ready else ModelDownloadState.Idle
                )
            }
        }
    }

    fun getModelFile(modelId: String): File {
        val model = findModel(modelId)
        val file = resolveExistingModelFile(model)
        if (!file.exists() && _downloadedModelIds.value.contains(model.id)) {
            _downloadedModelIds.value = _downloadedModelIds.value - model.id
        }
        return file
    }

    fun isModelDownloaded(modelId: String): Boolean {
        val model = findModel(modelId)
        val file = resolveExistingModelFile(model)
        val valid = validateOrDeleteFile(file, model)
        if (!valid && _downloadedModelIds.value.contains(model.id)) {
            _downloadedModelIds.value = _downloadedModelIds.value - model.id
        }
        return valid
    }

    fun getModelSizeBytes(modelId: String): Long {
        val file = getModelFile(modelId)
        return if (file.exists()) file.length() else 0L
    }

    fun deleteModel(modelId: String): Boolean {
        val model = findModel(modelId)
        val primary = File(modelsDir, model.fileName)
        val legacy = model.legacyFileName?.let { File(modelsDir, it) }
        val partFile = File(modelsDir, "${model.fileName}.part")
        val deletedPrimary = if (primary.exists()) primary.delete() else true
        val deletedLegacy = if (legacy != null && legacy.exists()) legacy.delete() else true
        if (partFile.exists() && !_activeDownloadIds.value.contains(model.id)) {
            partFile.delete()
        }
        val deleted = deletedPrimary && deletedLegacy
        if (deleted) {
            AppErrorReporter.resolve("WhisperModelManager")
            AppErrorReporter.resolve("WhisperProvider")
        }
        refreshDownloadedModels()
        synchronized(activeDownloadLock) {
            if (!_activeDownloadIds.value.contains(model.id)) {
                _downloadStates.value = _downloadStates.value + (model.id to ModelDownloadState.Idle)
            }
        }
        return deleted
    }

    fun markModelCorruptedAndRemoved(modelId: String) {
        val model = findModel(modelId)
        val primary = File(modelsDir, model.fileName)
        val legacy = model.legacyFileName?.let { File(modelsDir, it) }
        if (primary.exists()) primary.delete()
        if (legacy != null && legacy.exists()) legacy.delete()
        AppErrorReporter.resolve("WhisperModelManager")
        AppErrorReporter.resolve("WhisperProvider")
        refreshDownloadedModels()
        updateModelState(
            model.id,
            ModelDownloadState.Error(
                "Model file was corrupted and removed. Download it again.",
                canRetry = true
            )
        )
    }

    private val networkMonitor = com.example.util.NetworkMonitor(context)

    fun isConnectedToWifi(): Boolean = networkMonitor.isWifi()

    fun isOnline(): Boolean = networkMonitor.isOnline()

    fun isCellular(): Boolean = networkMonitor.isCellular()

    suspend fun downloadModel(modelId: String, allowMobileData: Boolean = true) {
        val model = findModel(modelId)

        val otherRunningModelName: String? = synchronized(activeDownloadLock) {
            val active = _activeDownloadIds.value
            if (model.id in active) {
                return
            }
            val otherId = active.firstOrNull()
            if (otherId != null) {
                findModel(otherId).displayName
            } else {
                _activeDownloadIds.value = active + model.id
                null
            }
        }

        if (otherRunningModelName != null) {
            updateModelState(
                model.id,
                ModelDownloadState.Error(
                    "Finish downloading $otherRunningModelName first",
                    canRetry = true
                )
            )
            return
        }

        updateModelState(
            model.id,
            ModelDownloadState.Downloading(0f, 0L, model.estimatedSizeBytes)
        )

        try {
            withContext(Dispatchers.IO) {
                downloadMutex.withLock {
                    downloadModelInternal(model, allowMobileData)
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                synchronized(activeDownloadLock) {
                    val cur = _downloadStates.value[model.id]
                    if (cur is ModelDownloadState.Downloading || cur is ModelDownloadState.Verifying) {
                        _downloadStates.value = _downloadStates.value + (model.id to ModelDownloadState.Idle)
                    }
                }
            }
            throw ce
        } finally {
            synchronized(activeDownloadLock) {
                _activeDownloadIds.value = _activeDownloadIds.value - model.id
            }
        }
    }

    private suspend fun downloadModelInternal(model: WhisperModelInfo, allowMobileData: Boolean) {
        val targetFile = File(modelsDir, model.fileName)
        val partFile = File(modelsDir, "${model.fileName}.part")

        if (validateOrDeleteFile(targetFile, model)) {
            refreshDownloadedModels()
            updateModelState(model.id, ModelDownloadState.Ready)
            AppErrorReporter.resolve("WhisperModelManager")
            AppErrorReporter.resolve("WhisperProvider")
            return
        }

        val networkBlockReason = networkMonitor.checkOnlineAllowed(
            allowMobileData = allowMobileData,
            actionLabel = "downloading speech model"
        )
        if (networkBlockReason != null) {
            updateModelState(model.id, ModelDownloadState.Error(networkBlockReason, canRetry = true))
            return
        }

        val usableSpace = context.filesDir.usableSpace
        val requiredSpace = model.estimatedSizeBytes + 40_000_000L
        if (usableSpace < requiredSpace) {
            updateModelState(
                model.id,
                ModelDownloadState.Error(
                    "Insufficient storage. Need at least ${(requiredSpace / (1024 * 1024))} MB free.",
                    canRetry = false
                )
            )
            return
        }

        var existingPartBytes = if (partFile.exists()) partFile.length() else 0L
        val maxValidBytes = (model.estimatedSizeBytes * 1.10).toLong()
        if (existingPartBytes > maxValidBytes) {
            partFile.delete()
            existingPartBytes = 0L
        }

        var connection: HttpURLConnection? = null
        var inputStream: InputStream? = null
        var outputStream: FileOutputStream? = null

        try {
            connection = connectionFactory(model.downloadUrl).apply {
                connectTimeout = 15000
                readTimeout = 20000
                if (existingPartBytes > 0L) {
                    setRequestProperty("Range", "bytes=$existingPartBytes-")
                }
            }

            val responseCode = connection.responseCode
            val isPartial = responseCode == HttpURLConnection.HTTP_PARTIAL && existingPartBytes > 0L
            val isOk = responseCode == HttpURLConnection.HTTP_OK

            if (!isOk && !isPartial) {
                if (responseCode == 416) {
                    partFile.delete()
                }
                updateModelState(
                    model.id,
                    ModelDownloadState.Error("Server returned code $responseCode. Check your internet connection.")
                )
                return
            }

            val contentLength = connection.contentLengthLong
            val resumeBaseBytes = if (isPartial) existingPartBytes else 0L
            val totalBytes = if (contentLength >= 0L) resumeBaseBytes + contentLength else -1L
            var bytesWritten = 0L
            var downloadedBytes = resumeBaseBytes

            updateModelState(
                model.id,
                ModelDownloadState.Downloading(
                    progressFraction = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f,
                    bytesDownloaded = downloadedBytes,
                    totalBytes = totalBytes
                )
            )

            inputStream = connection.inputStream
            outputStream = FileOutputStream(partFile, isPartial)

            val buffer = ByteArray(8192)
            var bytesRead: Int

            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                coroutineContext.ensureActive()
                outputStream.write(buffer, 0, bytesRead)
                bytesWritten += bytesRead
                downloadedBytes += bytesRead

                val fraction = if (totalBytes > 0L) {
                    (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    0.5f
                }
                updateModelState(
                    model.id,
                    ModelDownloadState.Downloading(fraction, downloadedBytes, totalBytes)
                )
            }

            outputStream.flush()
            outputStream.close()
            outputStream = null

            updateModelState(model.id, ModelDownloadState.Verifying)

            if (contentLength >= 0L && bytesWritten != contentLength) {
                partFile.delete()
                updateModelState(
                    model.id,
                    ModelDownloadState.Error(
                        "Download incomplete ($bytesWritten of $contentLength bytes received). Please retry."
                    )
                )
                return
            }

            val actualSize = partFile.length()
            if (!isModelSizeValid(actualSize, model.estimatedSizeBytes)) {
                partFile.delete()
                val actualMb = actualSize / (1024.0 * 1024.0)
                val expectedMb = model.estimatedSizeBytes / (1024.0 * 1024.0)
                updateModelState(
                    model.id,
                    ModelDownloadState.Error(
                        String.format(
                            Locale.US,
                            "Downloaded file size (%.1f MB) does not match expected size (~%.1f MB). Deleted corrupted download.",
                            actualMb,
                            expectedMb
                        )
                    )
                )
                return
            }

            if (model.sha256Hex != null) {
                val computedHash = calculateSha256(partFile)
                if (!computedHash.equals(model.sha256Hex, ignoreCase = true)) {
                    partFile.delete()
                    updateModelState(
                        model.id,
                        ModelDownloadState.Error("Downloaded model checksum mismatch. Corrupted file, please retry.")
                    )
                    return
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (partFile.renameTo(targetFile)) {
                refreshDownloadedModels()
                updateModelState(model.id, ModelDownloadState.Ready)
                AppErrorReporter.resolve("WhisperModelManager")
                AppErrorReporter.resolve("WhisperProvider")
            } else {
                partFile.delete()
                updateModelState(
                    model.id,
                    ModelDownloadState.Error("Failed to finalize model file in app storage.")
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("WhisperModelManager.downloadModel", e, AppErrorSeverity.ERROR, showBanner = true)
            updateModelState(
                model.id,
                ModelDownloadState.Error(e.localizedMessage ?: "Network error downloading model")
            )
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
