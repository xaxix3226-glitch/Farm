package com.example.domain.transcription

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

sealed interface QueuedModelStatus {
    data object NotDownloaded : QueuedModelStatus
    data class Queued(val position: Int) : QueuedModelStatus
    data class WaitingForNetwork(val reason: String? = null) : QueuedModelStatus
    data class Downloading(
        val progressFraction: Float,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : QueuedModelStatus
    data object Verifying : QueuedModelStatus
    data object Downloaded : QueuedModelStatus
    data class Failed(val errorMessage: String) : QueuedModelStatus
}

data class StoragePreflightResult(
    val hasEnoughSpace: Boolean,
    val requiredBytes: Long,
    val availableBytes: Long,
    val message: String? = null
)

/**
 * Single process-wide FIFO queue for offline Whisper model downloads.
 *
 * Persists queue order, failures, and the user's Wi-Fi/mobile-data preference in SharedPreferences
 * so WorkManager can resume automatically across process restarts, screen-off, and network drops.
 */
class WhisperModelDownloadQueue private constructor(context: Context) {

    private val appContext = context.applicationContext ?: context
    val modelManager = WhisperModelManager(appContext)

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val lock = Any()

    private val _queueOrder = MutableStateFlow<List<String>>(emptyList())
    val queueOrder: StateFlow<List<String>> = _queueOrder.asStateFlow()

    private val _activeModelId = MutableStateFlow<String?>(null)
    val activeModelId: StateFlow<String?> = _activeModelId.asStateFlow()

    private val _waitingForNetwork = MutableStateFlow(false)
    val waitingForNetwork: StateFlow<Boolean> = _waitingForNetwork.asStateFlow()

    private val _waitingForNetworkReason = MutableStateFlow<String?>(null)
    val waitingForNetworkReason: StateFlow<String?> = _waitingForNetworkReason.asStateFlow()

    private val _failedErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val failedErrors: StateFlow<Map<String, String>> = _failedErrors.asStateFlow()

    private val _modelStatuses = MutableStateFlow<Map<String, QueuedModelStatus>>(emptyMap())
    val modelStatuses: StateFlow<Map<String, QueuedModelStatus>> = _modelStatuses.asStateFlow()

    /**
     * Null means the user has not yet been asked whether to allow mobile data for model downloads.
     */
    private val _allowMobileDataPref = MutableStateFlow<Boolean?>(null)
    val allowMobileDataPref: StateFlow<Boolean?> = _allowMobileDataPref.asStateFlow()

    init {
        loadPersistedState()
        rebuildStatusesLocked()
        if (_queueOrder.value.isNotEmpty()) {
            scheduleWorker(replace = false)
        }
    }

    private fun loadPersistedState() {
        synchronized(lock) {
            val rawQueue = prefs.getString(KEY_QUEUE_ORDER, null).orEmpty()
            val parsedQueue = rawQueue
                .split(',')
                .mapNotNull { token -> token.trim().takeIf { it.isNotEmpty() } }
                .map { modelManager.normalizeModelId(it) }
                .distinct()
                .filterNot { modelManager.isModelDownloaded(it) }

            val rawErrors = prefs.getString(KEY_FAILED_ERRORS, null).orEmpty()
            val parsedErrors = mutableMapOf<String, String>()
            if (rawErrors.isNotBlank()) {
                rawErrors.split(ERROR_RECORD_SEP).forEach { entry ->
                    val idx = entry.indexOf(ERROR_KV_SEP)
                    if (idx > 0) {
                        val id = modelManager.normalizeModelId(entry.substring(0, idx))
                        val msg = entry.substring(idx + ERROR_KV_SEP.length)
                        if (msg.isNotBlank() && !modelManager.isModelDownloaded(id)) {
                            parsedErrors[id] = msg
                        }
                    }
                }
            }

            _allowMobileDataPref.value = if (prefs.contains(KEY_ALLOW_MOBILE_DATA)) {
                prefs.getBoolean(KEY_ALLOW_MOBILE_DATA, false)
            } else {
                null
            }
            _waitingForNetwork.value = prefs.getBoolean(KEY_WAITING_NETWORK, false)
            _waitingForNetworkReason.value = prefs.getString(KEY_WAITING_REASON, null)
            _queueOrder.value = parsedQueue
            _failedErrors.value = parsedErrors
        }
    }

    private fun persistLocked() {
        val editor = prefs.edit()
        editor.putString(KEY_QUEUE_ORDER, _queueOrder.value.joinToString(","))
        val serializedErrors = _failedErrors.value.entries.joinToString(ERROR_RECORD_SEP) { (k, v) ->
            "$k$ERROR_KV_SEP$v"
        }
        editor.putString(KEY_FAILED_ERRORS, serializedErrors)
        editor.putBoolean(KEY_WAITING_NETWORK, _waitingForNetwork.value)
        if (_waitingForNetworkReason.value != null) {
            editor.putString(KEY_WAITING_REASON, _waitingForNetworkReason.value)
        } else {
            editor.remove(KEY_WAITING_REASON)
        }
        val allowMobile = _allowMobileDataPref.value
        if (allowMobile != null) {
            editor.putBoolean(KEY_ALLOW_MOBILE_DATA, allowMobile)
        }
        editor.apply()
    }

    fun hasAskedNetworkPreference(): Boolean = _allowMobileDataPref.value != null

    fun allowMobileDataOrDefault(): Boolean = _allowMobileDataPref.value == true

    fun setNetworkPreference(allowMobileData: Boolean, rescheduleActiveQueue: Boolean = true) {
        val shouldReschedule: Boolean
        synchronized(lock) {
            val changed = _allowMobileDataPref.value != allowMobileData
            _allowMobileDataPref.value = allowMobileData
            if (changed && allowMobileData) {
                _waitingForNetwork.value = false
                _waitingForNetworkReason.value = null
            }
            persistLocked()
            rebuildStatusesLocked()
            shouldReschedule = rescheduleActiveQueue && _queueOrder.value.isNotEmpty()
        }
        if (shouldReschedule) {
            val active = _activeModelId.value
            if (active != null && !allowMobileData && modelManager.isCellular() && !modelManager.isConnectedToWifi()) {
                modelManager.pauseDownloadPreservingPart(active)
                synchronized(lock) {
                    _activeModelId.value = null
                    _waitingForNetwork.value = true
                    _waitingForNetworkReason.value = "Waiting for Wi-Fi to continue downloading."
                    persistLocked()
                    rebuildStatusesLocked()
                }
            }
            scheduleWorker(replace = true)
        }
    }

    fun checkStorageForModels(modelIds: List<String>): StoragePreflightResult {
        val missing = modelIds
            .map { modelManager.normalizeModelId(it) }
            .distinct()
            .filterNot { modelManager.isModelDownloaded(it) }
        if (missing.isEmpty()) {
            return StoragePreflightResult(true, 0L, modelManager.getUsableStorageBytes(), null)
        }
        val requiredBytes = missing.sumOf { id ->
            val model = modelManager.findModel(id)
            (model.estimatedSizeBytes - modelManager.getPartialBytes(id)).coerceAtLeast(0L)
        } + WhisperModelManager.STORAGE_BUFFER_BYTES
        val availableBytes = modelManager.getUsableStorageBytes()
        val ok = availableBytes >= requiredBytes
        val message = if (ok) null else String.format(
            Locale.US,
            "Not enough free storage. Need %s free, but only %s is available.",
            formatSizeMb(requiredBytes),
            formatSizeMb(availableBytes)
        )
        return StoragePreflightResult(ok, requiredBytes, availableBytes, message)
    }

    fun getUndownloadedModelsTotalBytes(extraIds: List<String>? = null): Long {
        val source = extraIds?.map { modelManager.normalizeModelId(it) }?.distinct()
            ?: modelManager.availableModels.map { it.id }
        return source
            .filterNot { modelManager.isModelDownloaded(it) }
            .sumOf { id ->
                val model = modelManager.findModel(id)
                (model.estimatedSizeBytes - modelManager.getPartialBytes(id)).coerceAtLeast(0L)
            }
    }

    fun getUndownloadedModelIds(): List<String> {
        modelManager.refreshDownloadedModels()
        return modelManager.availableModels
            .map { it.id }
            .filterNot { modelManager.isModelDownloaded(it) }
    }

    fun enqueue(modelId: String): Boolean {
        val normalized = modelManager.normalizeModelId(modelId)
        if (modelManager.isModelDownloaded(normalized)) {
            refreshStatuses()
            return false
        }
        val enqueued: Boolean
        synchronized(lock) {
            _failedErrors.value = _failedErrors.value - normalized
            val current = _queueOrder.value
            if (normalized !in current) {
                _queueOrder.value = current + normalized
                enqueued = true
            } else {
                enqueued = false
            }
            if (_queueOrder.value.size == 1 && _activeModelId.value == null) {
                val block = modelManager.onlineAllowedCheck(allowMobileDataOrDefault(), "downloading speech model")
                if (block != null) {
                    _waitingForNetwork.value = true
                    _waitingForNetworkReason.value = block
                } else {
                    _waitingForNetwork.value = false
                    _waitingForNetworkReason.value = null
                }
            }
            persistLocked()
            rebuildStatusesLocked()
        }
        scheduleWorker(replace = false)
        return enqueued
    }

    fun enqueueAllUndownloaded(): Int {
        val toAdd = getUndownloadedModelIds()
        var added = 0
        synchronized(lock) {
            val next = _queueOrder.value.toMutableList()
            val nextErrors = _failedErrors.value.toMutableMap()
            toAdd.forEach { id ->
                nextErrors.remove(id)
                if (id !in next) {
                    next.add(id)
                    added++
                }
            }
            _failedErrors.value = nextErrors
            _queueOrder.value = next
            if (next.isNotEmpty() && _activeModelId.value == null) {
                val block = modelManager.onlineAllowedCheck(allowMobileDataOrDefault(), "downloading speech model")
                _waitingForNetwork.value = block != null
                _waitingForNetworkReason.value = block
            }
            persistLocked()
            rebuildStatusesLocked()
        }
        if (toAdd.isNotEmpty()) {
            scheduleWorker(replace = false)
        }
        return added
    }

    fun retry(modelId: String) {
        val normalized = modelManager.normalizeModelId(modelId)
        modelManager.clearModelError(normalized)
        enqueue(normalized)
    }

    fun cancelOrRemove(modelId: String) {
        val normalized = modelManager.normalizeModelId(modelId)
        val wasActive: Boolean
        val remainingNotEmpty: Boolean
        synchronized(lock) {
            wasActive = _activeModelId.value == normalized
            _queueOrder.value = _queueOrder.value.filterNot { it == normalized }
            _failedErrors.value = _failedErrors.value - normalized
            if (wasActive) {
                _activeModelId.value = null
            }
            if (_queueOrder.value.isEmpty()) {
                _waitingForNetwork.value = false
                _waitingForNetworkReason.value = null
            }
            remainingNotEmpty = _queueOrder.value.isNotEmpty()
            persistLocked()
            rebuildStatusesLocked()
        }
        if (wasActive) {
            modelManager.cancelDownload(normalized)
        } else {
            modelManager.deletePartialFile(normalized)
            modelManager.clearModelError(normalized)
        }
        if (!remainingNotEmpty) {
            runCatching {
                WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
            }
        }
    }

    fun deleteModel(modelId: String): Boolean {
        val normalized = modelManager.normalizeModelId(modelId)
        if (_activeModelId.value == normalized || normalized in _queueOrder.value) {
            cancelOrRemove(normalized)
        }
        val deleted = modelManager.deleteModel(normalized)
        synchronized(lock) {
            _failedErrors.value = _failedErrors.value - normalized
            persistLocked()
            rebuildStatusesLocked()
        }
        return deleted
    }

    fun refreshStatuses() {
        modelManager.refreshDownloadedModels()
        synchronized(lock) {
            val cleanedQueue = _queueOrder.value.filterNot { modelManager.isModelDownloaded(it) }
            if (cleanedQueue.size != _queueOrder.value.size) {
                _queueOrder.value = cleanedQueue
                persistLocked()
            }
            rebuildStatusesLocked()
        }
    }

    internal fun peekNextModelId(): String? {
        synchronized(lock) {
            // Skip any model already downloaded.
            val nextQueue = _queueOrder.value.filterNot { modelManager.isModelDownloaded(it) }
            if (nextQueue.size != _queueOrder.value.size) {
                _queueOrder.value = nextQueue
                persistLocked()
                rebuildStatusesLocked()
            }
            return nextQueue.firstOrNull()
        }
    }

    internal fun markStarted(modelId: String) {
        synchronized(lock) {
            _activeModelId.value = modelId
            _waitingForNetwork.value = false
            _waitingForNetworkReason.value = null
            _failedErrors.value = _failedErrors.value - modelId
            persistLocked()
            rebuildStatusesLocked(
                activeOverride = QueuedModelStatus.Downloading(
                    progressFraction = modelManager.getPartialBytes(modelId).toFloat() /
                        modelManager.findModel(modelId).estimatedSizeBytes.coerceAtLeast(1L).toFloat(),
                    bytesDownloaded = modelManager.getPartialBytes(modelId),
                    totalBytes = modelManager.findModel(modelId).estimatedSizeBytes
                )
            )
        }
    }

    internal fun markProgress(modelId: String, fraction: Float, bytesDownloaded: Long, totalBytes: Long) {
        synchronized(lock) {
            if (_activeModelId.value != modelId) return
            val map = _modelStatuses.value.toMutableMap()
            map[modelId] = QueuedModelStatus.Downloading(fraction, bytesDownloaded, totalBytes)
            _modelStatuses.value = map
        }
    }

    internal fun markVerifying(modelId: String) {
        synchronized(lock) {
            if (_activeModelId.value != modelId) return
            val map = _modelStatuses.value.toMutableMap()
            map[modelId] = QueuedModelStatus.Verifying
            _modelStatuses.value = map
        }
    }

    internal fun markSucceeded(modelId: String) {
        synchronized(lock) {
            if (_activeModelId.value == modelId) _activeModelId.value = null
            _queueOrder.value = _queueOrder.value.filterNot { it == modelId }
            _failedErrors.value = _failedErrors.value - modelId
            if (_queueOrder.value.isEmpty()) {
                _waitingForNetwork.value = false
                _waitingForNetworkReason.value = null
            }
            persistLocked()
            rebuildStatusesLocked()
        }
    }

    internal fun markFailedAndPop(modelId: String, errorMessage: String) {
        synchronized(lock) {
            if (_activeModelId.value == modelId) _activeModelId.value = null
            _queueOrder.value = _queueOrder.value.filterNot { it == modelId }
            _failedErrors.value = _failedErrors.value + (modelId to errorMessage)
            if (_queueOrder.value.isEmpty()) {
                _waitingForNetwork.value = false
                _waitingForNetworkReason.value = null
            }
            persistLocked()
            rebuildStatusesLocked()
        }
    }

    internal fun markWaitingForNetwork(modelId: String, reason: String) {
        synchronized(lock) {
            if (_activeModelId.value == modelId) _activeModelId.value = null
            _waitingForNetwork.value = true
            _waitingForNetworkReason.value = reason
            persistLocked()
            rebuildStatusesLocked()
        }
    }

    internal fun markWorkerStoppedPreservingQueue(modelId: String?) {
        synchronized(lock) {
            if (modelId != null && _activeModelId.value == modelId) {
                _activeModelId.value = null
            }
            val block = modelManager.onlineAllowedCheck(allowMobileDataOrDefault(), "downloading speech model")
            if (block != null && _queueOrder.value.isNotEmpty()) {
                _waitingForNetwork.value = true
                _waitingForNetworkReason.value = block
            }
            persistLocked()
            rebuildStatusesLocked()
        }
    }

    internal fun isStillQueued(modelId: String): Boolean {
        synchronized(lock) {
            return modelId in _queueOrder.value
        }
    }

    internal fun getQueueSnapshot(): List<String> = synchronized(lock) { _queueOrder.value.toList() }

    private fun rebuildStatusesLocked(activeOverride: QueuedModelStatus? = null) {
        val downloaded = modelManager.downloadedModelIds.value
        val queue = _queueOrder.value
        val active = _activeModelId.value
        val waiting = _waitingForNetwork.value
        val waitReason = _waitingForNetworkReason.value
        val errors = _failedErrors.value
        val rawStates = modelManager.downloadStates.value

        val result = LinkedHashMap<String, QueuedModelStatus>()
        modelManager.availableModels.forEach { model ->
            val id = model.id
            result[id] = when {
                id in downloaded -> QueuedModelStatus.Downloaded
                id == active -> {
                    activeOverride ?: when (val s = rawStates[id]) {
                        is ModelDownloadState.Verifying -> QueuedModelStatus.Verifying
                        is ModelDownloadState.Downloading -> QueuedModelStatus.Downloading(
                            s.progressFraction,
                            s.bytesDownloaded,
                            s.totalBytes
                        )
                        else -> QueuedModelStatus.Downloading(0f, modelManager.getPartialBytes(id), model.estimatedSizeBytes)
                    }
                }
                id in queue -> {
                    val pos = queue.indexOf(id)
                    if (waiting && pos == 0) {
                        QueuedModelStatus.WaitingForNetwork(waitReason)
                    } else {
                        QueuedModelStatus.Queued(position = pos + 1)
                    }
                }
                errors.containsKey(id) -> QueuedModelStatus.Failed(errors.getValue(id))
                else -> QueuedModelStatus.NotDownloaded
            }
        }
        _modelStatuses.value = result
    }

    private fun scheduleWorker(replace: Boolean) {
        val networkType = if (allowMobileDataOrDefault()) {
            NetworkType.CONNECTED
        } else {
            NetworkType.UNMETERED
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()
        val request = OneTimeWorkRequestBuilder<WhisperModelDownloadWorker>()
            .setConstraints(constraints)
            .addTag(WORK_TAG)
            .build()
        runCatching {
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }
    }

    fun formatSizeMb(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 100.0) {
            "${mb.toInt()} MB"
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "whisper_model_download_queue"
        const val WORK_TAG = "whisper_model_download"

        private const val PREFS_NAME = "clipfarm_whisper_download_queue_prefs"
        private const val KEY_QUEUE_ORDER = "queue_order"
        private const val KEY_FAILED_ERRORS = "failed_errors"
        private const val KEY_ALLOW_MOBILE_DATA = "allow_mobile_data"
        private const val KEY_WAITING_NETWORK = "waiting_for_network"
        private const val KEY_WAITING_REASON = "waiting_for_network_reason"
        private const val ERROR_RECORD_SEP = "\n;;\n"
        private const val ERROR_KV_SEP = "::="

        @Volatile
        private var instance: WhisperModelDownloadQueue? = null

        fun getInstance(context: Context): WhisperModelDownloadQueue {
            return instance ?: synchronized(this) {
                instance ?: WhisperModelDownloadQueue(context.applicationContext ?: context).also {
                    instance = it
                }
            }
        }
    }
}
