package com.example.domain.transcription

import android.app.ActivityManager
import android.content.Context
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class WhisperModelInfo(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val estimatedSizeBytes: Long,
    val speedNote: String,
    val warningNote: String? = null,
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

sealed interface ModelDownloadOutcome {
    data object Success : ModelDownloadOutcome
    data class WaitingForNetwork(val reason: String) : ModelDownloadOutcome
    data object Cancelled : ModelDownloadOutcome
    data class Failed(val message: String, val canRetry: Boolean = true) : ModelDownloadOutcome
}

class WhisperModelManager(private val context: Context) {

    // Multilingual quantized GGML models keep file sizes compact and never bundle weights in APK.
    val modelFast = WhisperModelInfo(
        id = MODEL_ID_TINY,
        displayName = "Tiny",
        fileName = "ggml-tiny-q5_1.bin",
        legacyFileName = "ggml-tiny.en-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
        estimatedSizeBytes = 32_200_000L,
        speedNote = "Fastest, lowest accuracy"
    )

    val modelAccurate = WhisperModelInfo(
        id = MODEL_ID_BASE,
        displayName = "Base",
        fileName = "ggml-base-q5_1.bin",
        legacyFileName = "ggml-base.en-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
        estimatedSizeBytes = 59_700_000L,
        speedNote = "Fast, basic accuracy"
    )

    val modelBest = WhisperModelInfo(
        id = MODEL_ID_SMALL,
        displayName = "Small",
        fileName = "ggml-small-q5_1.bin",
        legacyFileName = "ggml-small.en-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin",
        estimatedSizeBytes = 190_085_487L,
        speedNote = "Recommended, much more accurate"
    )

    val modelSmall: WhisperModelInfo
        get() = modelBest

    val modelMedium = WhisperModelInfo(
        id = MODEL_ID_MEDIUM,
        displayName = "Medium",
        fileName = "ggml-medium-q5_0.bin",
        legacyFileName = "ggml-medium-q5_1.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-medium-q5_0.bin",
        estimatedSizeBytes = 539_212_467L,
        speedNote = "Most accurate, slow, large download",
        warningNote = "Warning: may be slow or run out of memory on weaker devices"
    )

    private val allModels: List<WhisperModelInfo>
        get() = listOf(modelFast, modelAccurate, modelBest, modelMedium)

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

    fun getAvailableRamBytes(): Long {
        return try {
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager.getMemoryInfo(memInfo)
            memInfo.availMem
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }

    fun isLowMemoryDevice(): Boolean {
        return try {
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            actManager.getMemoryInfo(memInfo)
            actManager.isLowRamDevice || memInfo.lowMemory
        } catch (_: Exception) {
            false
        }
    }

    val availableModels: List<WhisperModelInfo>
        get() = allModels

    private val modelPrefs by lazy {
        val prefContext = context.applicationContext ?: context
        prefContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val modelsDir = File(context.filesDir, "whisper_models").apply { mkdirs() }

    private val downloadMutex = Mutex()
    private val activeDownloadLock = Any()
    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()
    private val activeConnections = ConcurrentHashMap<String, HttpURLConnection>()
    private val userCancelledIds = ConcurrentHashMap.newKeySet<String>()

    internal var connectionFactory: (String) -> HttpURLConnection = { urlString ->
        URL(urlString).openConnection() as HttpURLConnection
    }

    private val _downloadStates = MutableStateFlow<Map<String, ModelDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, ModelDownloadState>> = _downloadStates.asStateFlow()

    private val _activeDownloadIds = MutableStateFlow<Set<String>>(emptySet())
    val activeDownloadIds: StateFlow<Set<String>> = _activeDownloadIds.asStateFlow()

    private val _selectedModelId = MutableStateFlow(loadPersistedOrDefaultModelId())
    val selectedModelId: StateFlow<String> = _selectedModelId.asStateFlow()

    private val _downloadedModelIds = MutableStateFlow(scanDownloadedModelIds())
    val downloadedModelIds: StateFlow<Set<String>> = _downloadedModelIds.asStateFlow()

    fun normalizeModelId(modelId: String?): String {
        return when (modelId?.trim()?.lowercase(Locale.US)) {
            "fast", "tiny" -> MODEL_ID_TINY
            "accurate", "base" -> MODEL_ID_BASE
            "best", "small" -> MODEL_ID_SMALL
            "medium" -> MODEL_ID_MEDIUM
            else -> MODEL_ID_TINY
        }
    }

    fun findModel(modelId: String): WhisperModelInfo {
        val resolved = normalizeModelId(modelId)
        return allModels.find { it.id == resolved } ?: modelFast
    }

    fun formatModelSizeMb(sizeBytes: Long): String {
        val mb = (sizeBytes.toDouble() / (1024.0 * 1024.0)).roundToInt().coerceAtLeast(1)
        return "$mb MB"
    }

    private fun loadPersistedOrDefaultModelId(): String {
        val saved = runCatching { modelPrefs.getString(KEY_SELECTED_MODEL_ID, null) }.getOrNull()
        if (!saved.isNullOrBlank()) {
            val normalized = saved.trim().lowercase(Locale.US)
            if (normalized in setOf("fast", "tiny", "accurate", "base", "best", "small", "medium")) {
                return normalizeModelId(normalized)
            }
        }
        return determineDefaultModelId()
    }

    private fun persistSelectedModelId(modelId: String) {
        runCatching {
            modelPrefs.edit().putString(KEY_SELECTED_MODEL_ID, normalizeModelId(modelId)).apply()
        }
    }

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
        return allModels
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
     * Defaults to Tiny (`fast`) on low-end 4–6 GB RAM devices so on-device transcription
     * runs reliably without OOM or UI sluggishness.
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

    @Volatile
    private var previousSelectedModelId: String? = null

    fun selectModel(modelId: String, persist: Boolean = true) {
        val resolvedId = findModel(modelId).id
        val currentId = _selectedModelId.value
        if (persist && currentId != resolvedId && isModelDownloaded(currentId)) {
            previousSelectedModelId = currentId
        }
        _selectedModelId.value = resolvedId
        if (persist) {
            persistSelectedModelId(resolvedId)
        }
        refreshDownloadedModels()
        val isValid = isModelDownloaded(resolvedId)
        synchronized(activeDownloadLock) {
            val current = _downloadStates.value[resolvedId]
            if (current !is ModelDownloadState.Downloading &&
                current !is ModelDownloadState.Verifying &&
                current !is ModelDownloadState.Error
            ) {
                _downloadStates.value = _downloadStates.value + (
                    resolvedId to if (isValid) ModelDownloadState.Ready else ModelDownloadState.Idle
                )
            }
        }
    }

    fun revertToPreviousModel(failedModelId: String): String? {
        val failedResolved = findModel(failedModelId).id
        val prev = previousSelectedModelId?.takeIf { it != failedResolved && isModelDownloaded(it) }
            ?: return null
        previousSelectedModelId = null
        selectModel(prev, persist = true)
        return prev
    }

    fun recordModelError(modelId: String, message: String, canRetry: Boolean = true) {
        val resolvedId = findModel(modelId).id
        updateModelState(resolvedId, ModelDownloadState.Error(message, canRetry = canRetry))
    }

    fun clearModelError(modelId: String) {
        val resolvedId = findModel(modelId).id
        synchronized(activeDownloadLock) {
            if (_downloadStates.value[resolvedId] is ModelDownloadState.Error) {
                val ready = isModelDownloaded(resolvedId)
                _downloadStates.value = _downloadStates.value + (
                    resolvedId to if (ready) ModelDownloadState.Ready else ModelDownloadState.Idle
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

    fun getPartialFile(modelId: String): File {
        val model = findModel(modelId)
        return File(modelsDir, "${model.fileName}.part")
    }

    fun getPartialBytes(modelId: String): Long {
        val partFile = getPartialFile(modelId)
        return if (partFile.exists()) partFile.length() else 0L
    }

    fun hasPartialFile(modelId: String): Boolean = getPartialBytes(modelId) > 0L

    fun deletePartialFile(modelId: String) {
        val partFile = getPartialFile(modelId)
        if (partFile.exists()) {
            runCatching { partFile.delete() }
        }
    }

    fun requiredDownloadSpaceBytes(modelId: String): Long {
        val model = findModel(modelId)
        val remaining = (model.estimatedSizeBytes - getPartialBytes(modelId)).coerceAtLeast(0L)
        return remaining + STORAGE_BUFFER_BYTES
    }

    fun getUsableStorageBytes(): Long = runCatching { context.filesDir.usableSpace }.getOrDefault(Long.MAX_VALUE)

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

    fun cancelDownload(modelId: String) {
        val model = findModel(modelId)
        userCancelledIds.add(model.id)
        activeDownloadJobs.remove(model.id)?.cancel()
        activeConnections.remove(model.id)?.let { conn ->
            runCatching { conn.disconnect() }
        }
        val partFile = File(modelsDir, "${model.fileName}.part")
        if (partFile.exists()) {
            runCatching { partFile.delete() }
        }
        synchronized(activeDownloadLock) {
            _activeDownloadIds.value = _activeDownloadIds.value - model.id
            val cur = _downloadStates.value[model.id]
            if (cur is ModelDownloadState.Downloading || cur is ModelDownloadState.Verifying) {
                _downloadStates.value = _downloadStates.value + (model.id to ModelDownloadState.Idle)
            }
        }
    }

    fun pauseDownloadPreservingPart(modelId: String) {
        val model = findModel(modelId)
        activeDownloadJobs.remove(model.id)?.cancel()
        activeConnections.remove(model.id)?.let { conn ->
            runCatching { conn.disconnect() }
        }
        synchronized(activeDownloadLock) {
            _activeDownloadIds.value = _activeDownloadIds.value - model.id
        }
    }

    private val networkMonitor by lazy { com.example.util.NetworkMonitor(context) }

    internal var onlineAllowedCheck: (allowMobileData: Boolean, actionLabel: String) -> String? = { allowMobileData, actionLabel ->
        networkMonitor.checkOnlineAllowed(allowMobileData = allowMobileData, actionLabel = actionLabel)
    }

    fun isConnectedToWifi(): Boolean = networkMonitor.isWifi()

    fun isOnline(): Boolean = networkMonitor.isOnline()

    fun isCellular(): Boolean = networkMonitor.isCellular()

    suspend fun downloadModel(modelId: String, allowMobileData: Boolean = true) {
        downloadModelForQueue(modelId, allowMobileData = allowMobileData)
    }

    suspend fun downloadModelForQueue(
        modelId: String,
        allowMobileData: Boolean = true,
        onProgress: (fraction: Float, bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
        onVerifying: () -> Unit = {}
    ): ModelDownloadOutcome {
        val model = findModel(modelId)
        userCancelledIds.remove(model.id)

        val otherRunningModelName: String? = synchronized(activeDownloadLock) {
            val active = _activeDownloadIds.value
            if (model.id in active) {
                return ModelDownloadOutcome.Success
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
            val msg = "Finish downloading $otherRunningModelName first"
            updateModelState(
                model.id,
                ModelDownloadState.Error(msg, canRetry = true)
            )
            return ModelDownloadOutcome.Failed(msg, canRetry = true)
        }

        coroutineContext[Job]?.let { job ->
            activeDownloadJobs[model.id] = job
        }

        val initialPart = getPartialBytes(model.id)
        val initialFrac = if (model.estimatedSizeBytes > 0L) {
            (initialPart.toFloat() / model.estimatedSizeBytes.toFloat()).coerceIn(0f, 0.99f)
        } else 0f
        updateModelState(
            model.id,
            ModelDownloadState.Downloading(initialFrac, initialPart, model.estimatedSizeBytes)
        )

        return try {
            withContext(Dispatchers.IO) {
                downloadMutex.withLock {
                    downloadModelInternal(model, allowMobileData, onProgress, onVerifying)
                }
            }
        } catch (ce: CancellationException) {
            val wasUserCancelled = userCancelledIds.remove(model.id)
            withContext(NonCancellable) {
                if (wasUserCancelled) {
                    val partFile = File(modelsDir, "${model.fileName}.part")
                    if (partFile.exists()) {
                        runCatching { partFile.delete() }
                    }
                }
                synchronized(activeDownloadLock) {
                    val cur = _downloadStates.value[model.id]
                    if (cur is ModelDownloadState.Downloading || cur is ModelDownloadState.Verifying) {
                        _downloadStates.value = _downloadStates.value + (model.id to ModelDownloadState.Idle)
                    }
                }
            }
            if (wasUserCancelled) {
                ModelDownloadOutcome.Cancelled
            } else {
                throw ce
            }
        } finally {
            activeDownloadJobs.remove(model.id)
            activeConnections.remove(model.id)
            userCancelledIds.remove(model.id)
            synchronized(activeDownloadLock) {
                _activeDownloadIds.value = _activeDownloadIds.value - model.id
            }
        }
    }

    private suspend fun downloadModelInternal(
        model: WhisperModelInfo,
        allowMobileData: Boolean,
        onProgress: (fraction: Float, bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
        onVerifying: () -> Unit = {}
    ): ModelDownloadOutcome {
        val targetFile = File(modelsDir, model.fileName)
        val partFile = File(modelsDir, "${model.fileName}.part")

        if (validateOrDeleteFile(targetFile, model)) {
            refreshDownloadedModels()
            updateModelState(model.id, ModelDownloadState.Ready)
            AppErrorReporter.resolve("WhisperModelManager")
            AppErrorReporter.resolve("WhisperProvider")
            return ModelDownloadOutcome.Success
        }

        val networkBlockReason = onlineAllowedCheck(
            allowMobileData,
            "downloading speech model"
        )
        if (networkBlockReason != null) {
            updateModelState(model.id, ModelDownloadState.Error(networkBlockReason, canRetry = true))
            return ModelDownloadOutcome.WaitingForNetwork(networkBlockReason)
        }

        val usableSpace = context.filesDir.usableSpace
        val requiredSpace = model.estimatedSizeBytes + STORAGE_BUFFER_BYTES
        if (usableSpace < requiredSpace) {
            val msg = "Insufficient storage. Need at least ${(requiredSpace / (1024 * 1024))} MB free."
            updateModelState(
                model.id,
                ModelDownloadState.Error(msg, canRetry = true)
            )
            return ModelDownloadOutcome.Failed(msg, canRetry = true)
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
        var lastCallbackTimeMs = 0L

        try {
            coroutineContext.ensureActive()
            connection = connectionFactory(model.downloadUrl).apply {
                connectTimeout = 30000
                readTimeout = 90000
                if (existingPartBytes > 0L) {
                    setRequestProperty("Range", "bytes=$existingPartBytes-")
                }
            }
            activeConnections[model.id] = connection

            val responseCode = connection.responseCode
            val isPartial = responseCode == HttpURLConnection.HTTP_PARTIAL && existingPartBytes > 0L
            val isOk = responseCode == HttpURLConnection.HTTP_OK

            if (!isOk && !isPartial) {
                if (responseCode == 416) {
                    partFile.delete()
                }
                val responseDetail = runCatching { connection.responseMessage }.getOrNull()?.takeIf { it.isNotBlank() }
                val detailSuffix = if (responseDetail != null) " ($responseDetail)" else ""
                val msg = "HTTP $responseCode$detailSuffix while downloading ${model.displayName}."
                updateModelState(model.id, ModelDownloadState.Error(msg))
                return ModelDownloadOutcome.Failed(msg, canRetry = true)
            }

            val contentLength = connection.contentLengthLong
            val resumeBaseBytes = if (isPartial) existingPartBytes else 0L
            val totalBytes = if (contentLength >= 0L) resumeBaseBytes + contentLength else -1L
            var bytesWritten = 0L
            var downloadedBytes = resumeBaseBytes

            val initialFrac = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else 0f
            updateModelState(
                model.id,
                ModelDownloadState.Downloading(
                    progressFraction = initialFrac,
                    bytesDownloaded = downloadedBytes,
                    totalBytes = totalBytes
                )
            )
            onProgress(initialFrac, downloadedBytes, totalBytes)

            inputStream = connection.inputStream
            outputStream = FileOutputStream(partFile, isPartial)

            val buffer = ByteArray(8192)
            var bytesRead: Int

            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                coroutineContext.ensureActive()
                if (userCancelledIds.contains(model.id)) {
                    throw CancellationException("Download cancelled by user")
                }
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
                val now = System.currentTimeMillis()
                if (now - lastCallbackTimeMs >= 350L) {
                    lastCallbackTimeMs = now
                    onProgress(fraction, downloadedBytes, totalBytes)
                }
            }

            coroutineContext.ensureActive()
            if (userCancelledIds.contains(model.id)) {
                throw CancellationException("Download cancelled by user")
            }

            outputStream.flush()
            outputStream.close()
            outputStream = null

            updateModelState(model.id, ModelDownloadState.Verifying)
            onVerifying()

            if (contentLength >= 0L && bytesWritten != contentLength) {
                if (onlineAllowedCheck(allowMobileData, "downloading speech model") != null) {
                    val waitReason = "Connection lost while downloading ${model.displayName}. Waiting for network."
                    updateModelState(model.id, ModelDownloadState.Idle)
                    return ModelDownloadOutcome.WaitingForNetwork(waitReason)
                }
                partFile.delete()
                val msg = "Download incomplete ($bytesWritten of $contentLength bytes received). Please retry."
                updateModelState(model.id, ModelDownloadState.Error(msg))
                return ModelDownloadOutcome.Failed(msg, canRetry = true)
            }

            val actualSize = partFile.length()
            if (!isModelSizeValid(actualSize, model.estimatedSizeBytes)) {
                partFile.delete()
                val actualMb = actualSize / (1024.0 * 1024.0)
                val expectedMb = model.estimatedSizeBytes / (1024.0 * 1024.0)
                val msg = String.format(
                    Locale.US,
                    "Downloaded file size (%.1f MB) does not match expected size (~%.1f MB). Deleted corrupted download.",
                    actualMb,
                    expectedMb
                )
                updateModelState(model.id, ModelDownloadState.Error(msg))
                return ModelDownloadOutcome.Failed(msg, canRetry = true)
            }

            if (model.sha256Hex != null) {
                val computedHash = calculateSha256(partFile)
                if (!computedHash.equals(model.sha256Hex, ignoreCase = true)) {
                    partFile.delete()
                    val msg = "Downloaded model checksum mismatch. Corrupted file, please retry."
                    updateModelState(model.id, ModelDownloadState.Error(msg))
                    return ModelDownloadOutcome.Failed(msg, canRetry = true)
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            return if (partFile.renameTo(targetFile)) {
                refreshDownloadedModels()
                updateModelState(model.id, ModelDownloadState.Ready)
                AppErrorReporter.resolve("WhisperModelManager")
                AppErrorReporter.resolve("WhisperProvider")
                ModelDownloadOutcome.Success
            } else {
                partFile.delete()
                val msg = "Failed to finalize model file in app storage."
                updateModelState(model.id, ModelDownloadState.Error(msg))
                ModelDownloadOutcome.Failed(msg, canRetry = true)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (userCancelledIds.contains(model.id)) {
                throw CancellationException("Download cancelled by user", e)
            }
            val blockReason = onlineAllowedCheck(allowMobileData, "downloading speech model")
            val isIoNetworkDrop = e is java.io.IOException && (
                blockReason != null ||
                    e is java.net.UnknownHostException ||
                    e is java.net.SocketTimeoutException ||
                    e is java.net.ConnectException ||
                    e is java.net.NoRouteToHostException ||
                    e is java.net.SocketException
                )
            if (isIoNetworkDrop) {
                val reason = blockReason ?: "Waiting for network to resume ${model.displayName}."
                updateModelState(model.id, ModelDownloadState.Idle)
                return ModelDownloadOutcome.WaitingForNetwork(reason)
            }
            AppErrorReporter.report("WhisperModelManager.downloadModel", e, AppErrorSeverity.ERROR, showBanner = true)
            val realMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            updateModelState(
                model.id,
                ModelDownloadState.Error(realMsg, canRetry = true)
            )
            return ModelDownloadOutcome.Failed(realMsg, canRetry = true)
        } finally {
            activeConnections.remove(model.id)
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

    companion object {
        const val MODEL_ID_TINY = "fast"
        const val MODEL_ID_BASE = "accurate"
        const val MODEL_ID_SMALL = "best"
        const val MODEL_ID_MEDIUM = "medium"
        const val STORAGE_BUFFER_BYTES = 40_000_000L

        private const val PREFS_NAME = "clipfarm_whisper_model_prefs"
        private const val KEY_SELECTED_MODEL_ID = "selected_whisper_model_id"
    }
}
