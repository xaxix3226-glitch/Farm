package com.example.export

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.domain.model.Clip
import com.example.domain.model.Job
import com.example.export.db.ExportJobEntity
import com.example.export.db.ExportQueueDatabase
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@Serializable
enum class QueueItemStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED,
    INTERRUPTED,
    CANCELLED
}

@Serializable
data class ExportQueueItem(
    val id: String = UUID.randomUUID().toString(),
    val jobId: String,
    val projectName: String,
    val clipId: String,
    val clipTitle: String,
    val sourceUri: String,
    val sourceName: String,
    val startMs: Long,
    val endMs: Long,
    val status: QueueItemStatus = QueueItemStatus.QUEUED,
    val progressPercent: Int = 0,
    val phaseMessage: String = "Waiting",
    val errorMessage: String? = null,
    val workRequestId: String? = null,
    val runLater: Boolean = false,
    val outputUriString: String? = null,
    val outputFilePath: String? = null,
    val outputDisplayName: String? = null,
    val savedLocation: String? = null,
    val waitingReason: String? = null,
    val isCoolingDown: Boolean = false,
    val orderIndex: Long = nextOrder(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

private val orderCounter = AtomicLong(1L)
private fun nextOrder(): Long = orderCounter.getAndIncrement()

/**
 * Room-backed + WorkManager-chained persistent FIFO queue for background clip exports.
 * - Uses ONE unique work chain ([UNIQUE_EXPORT_CHAIN]) with [Constraints.NONE] so exports
 *   never stall on unnecessary constraints and never run concurrently.
 * - Persists all items in Room ([ExportQueueDatabase]) so process kills and reboots
 *   recover unfinished jobs cleanly as [QueueItemStatus.INTERRUPTED].
 */
class ExportQueueRepository(private val context: Context) {

    private val appContext = context.applicationContext
    private val legacyQueueFile = File(appContext.filesDir, "export_queue.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private fun dao() = ExportQueueDatabase.getInstance(appContext).exportJobDao()

    val items: StateFlow<List<ExportQueueItem>> = sharedItemsFlow.asStateFlow()

    init {
        loadFromDatabaseAndMigrateIfNeeded()
    }

    private fun loadFromDatabaseAndMigrateIfNeeded() {
        synchronized(sharedLock) {
            try {
                val dbItems = dao().getAllSync().map { it.toDomain() }
                if (dbItems.isNotEmpty()) {
                    val maxOrder = dbItems.maxOfOrNull { it.orderIndex } ?: 0L
                    if (maxOrder >= orderCounter.get()) {
                        orderCounter.set(maxOrder + 1L)
                    }
                    sharedItemsFlow.value = recomputeWaitingReasons(dbItems)
                    return
                }
                if (legacyQueueFile.exists()) {
                    val raw = legacyQueueFile.readText()
                    if (raw.isNotBlank()) {
                        val migrated = json.decodeFromString<List<ExportQueueItem>>(raw)
                        val maxOrder = migrated.maxOfOrNull { it.orderIndex } ?: 0L
                        if (maxOrder >= orderCounter.get()) {
                            orderCounter.set(maxOrder + 1L)
                        }
                        persistLocked(migrated)
                    } else {
                        sharedItemsFlow.value = emptyList()
                    }
                    runCatching { legacyQueueFile.delete() }.onFailure { t ->
                        AppErrorReporter.report(
                            source = "ExportQueueRepository.deleteLegacyQueue",
                            throwable = t,
                            severity = AppErrorSeverity.WARNING,
                            showBanner = false
                        )
                    }
                } else {
                    sharedItemsFlow.value = emptyList()
                }
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "ExportQueueRepository.init",
                    throwable = e,
                    userMessage = "Failed loading export queue from database: ${e.localizedMessage}",
                    severity = AppErrorSeverity.ERROR,
                    showBanner = true
                )
            }
        }
    }

    fun reloadFromDatabase() {
        synchronized(sharedLock) {
            val dbItems = try {
                dao().getAllSync().map { it.toDomain() }
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "ExportQueueRepository.reload",
                    throwable = e,
                    userMessage = "Failed reloading export queue: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
                emptyList()
            }
            val maxOrder = dbItems.maxOfOrNull { it.orderIndex } ?: 0L
            if (maxOrder >= orderCounter.get()) {
                orderCounter.set(maxOrder + 1L)
            }
            sharedItemsFlow.value = recomputeWaitingReasons(dbItems)
        }
    }

    private fun recomputeWaitingReasons(list: List<ExportQueueItem>): List<ExportQueueItem> {
        val sorted = list.sortedBy { it.orderIndex }
        val activeAheadList = sorted.filter {
            it.status == QueueItemStatus.RUNNING || (it.status == QueueItemStatus.QUEUED && !it.runLater)
        }
        return sorted.map { item ->
            if (item.status != QueueItemStatus.QUEUED) {
                if (item.waitingReason != null) item.copy(waitingReason = null) else item
            } else if (item.runLater) {
                val reason = "Run later is on — tap Start all"
                if (item.waitingReason != reason || item.phaseMessage != "Waiting") {
                    item.copy(waitingReason = reason)
                } else item
            } else {
                val ahead = activeAheadList.firstOrNull {
                    it.id != item.id && (it.status == QueueItemStatus.RUNNING || it.orderIndex < item.orderIndex)
                }
                val reason = if (ahead != null) {
                    val label = ahead.projectName.ifBlank { ahead.clipTitle }.ifBlank { "previous job" }
                    "Waiting behind $label"
                } else {
                    "Queued to start"
                }
                if (item.waitingReason != reason) item.copy(waitingReason = reason) else item
            }
        }
    }

    private fun persistLocked(updated: List<ExportQueueItem>) {
        val normalized = recomputeWaitingReasons(updated)
        sharedItemsFlow.value = normalized
        try {
            val jobDao = dao()
            val existingIds = jobDao.getAllSync().map { it.id }.toSet()
            val nextIds = normalized.map { it.id }.toSet()
            val removedIds = existingIds - nextIds
            for (rid in removedIds) {
                jobDao.deleteById(rid)
            }
            if (normalized.isNotEmpty()) {
                jobDao.upsertAll(normalized.map { ExportJobEntity.fromDomain(it) })
            }
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "ExportQueueRepository.persist",
                throwable = e,
                userMessage = "Failed saving export queue: ${e.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = true
            )
        }
    }

    fun hasActiveJob(jobId: String): Boolean {
        synchronized(sharedLock) {
            return sharedItemsFlow.value.any {
                it.jobId == jobId && (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING)
            }
        }
    }

    fun enqueueJob(
        job: Job,
        runLater: Boolean = false,
        enqueueWithWorkManager: Boolean = true
    ): List<ExportQueueItem> = enqueueJobClips(
        job = job,
        clipsToQueue = job.clips,
        enqueueWithWorkManager = enqueueWithWorkManager,
        runLater = runLater
    )

    fun enqueueJobClips(
        job: Job,
        clipsToQueue: List<Clip> = job.clips,
        enqueueWithWorkManager: Boolean = true,
        runLater: Boolean = false
    ): List<ExportQueueItem> {
        if (clipsToQueue.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val created = mutableListOf<ExportQueueItem>()

        synchronized(sharedLock) {
            val current = sharedItemsFlow.value.toMutableList()
            val needsNewItems = clipsToQueue.any { clip ->
                current.none {
                    it.jobId == job.id &&
                        it.clipId == clip.id &&
                        (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING)
                }
            }
            if (!needsNewItems) {
                return clipsToQueue.mapNotNull { clip ->
                    current.find {
                        it.jobId == job.id &&
                            it.clipId == clip.id &&
                            (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING)
                    }
                }
            }

            var workReqId: String? = null
            if (enqueueWithWorkManager && !runLater) {
                workReqId = scheduleJobWorker(job.id)
            }

            for (clip in clipsToQueue) {
                val existingActive = current.find {
                    it.jobId == job.id &&
                        it.clipId == clip.id &&
                        (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING)
                }
                if (existingActive != null) {
                    created.add(existingActive)
                    continue
                }
                val itemId = UUID.randomUUID().toString()
                val item = ExportQueueItem(
                    id = itemId,
                    jobId = job.id,
                    projectName = job.name.ifBlank { job.sourceName.substringBeforeLast(".") },
                    clipId = clip.id,
                    clipTitle = clip.title,
                    sourceUri = job.sourceUri,
                    sourceName = job.sourceName,
                    startMs = clip.startMs,
                    endMs = clip.endMs,
                    status = QueueItemStatus.QUEUED,
                    progressPercent = 0,
                    phaseMessage = if (runLater) "Waiting (Run later)" else "Waiting",
                    workRequestId = workReqId,
                    runLater = runLater,
                    orderIndex = nextOrder(),
                    createdAt = now,
                    updatedAt = now
                )
                current.add(item)
                created.add(item)
            }
            persistLocked(current)
        }
        return created
    }

    /**
     * Releases all deferred ("Run later") items and appends their distinct jobs into the single
     * sequential WorkManager chain in FIFO order.
     */
    fun startAllDeferred(enqueueWithWorkManager: Boolean = true): Int {
        val startedJobIds = linkedSetOf<String>()
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val updated = sharedItemsFlow.value.map { item ->
                if (item.status == QueueItemStatus.QUEUED && item.runLater) {
                    startedJobIds.add(item.jobId)
                    item.copy(
                        runLater = false,
                        phaseMessage = "Waiting",
                        updatedAt = now
                    )
                } else {
                    if (item.status == QueueItemStatus.QUEUED && !item.runLater) {
                        startedJobIds.add(item.jobId)
                    }
                    item
                }
            }
            if (enqueueWithWorkManager && startedJobIds.isNotEmpty()) {
                val workIdsByJob = startedJobIds.associateWith { jid -> scheduleJobWorker(jid) }
                val withWorkIds = updated.map { item ->
                    if (item.status == QueueItemStatus.QUEUED && !item.runLater && workIdsByJob.containsKey(item.jobId)) {
                        item.copy(workRequestId = workIdsByJob[item.jobId] ?: item.workRequestId)
                    } else item
                }
                persistLocked(withWorkIds)
            } else {
                persistLocked(updated)
            }
        }
        return startedJobIds.size
    }

    /**
     * Recovers orphaned [QueueItemStatus.RUNNING] items on startup/boot into [QueueItemStatus.QUEUED]
     * ("Waiting to resume...") and re-enqueues active non-deferred queued jobs onto WorkManager's
     * sequential [UNIQUE_EXPORT_CHAIN] in FIFO order. Items already in [QueueItemStatus.INTERRUPTED]
     * remain interrupted so the user can inspect and tap Retry.
     */
    fun resumeUnfinishedOnStartup(enqueueWithWorkManager: Boolean = true): Int {
        var resumedItems = 0
        val jobIdsToSchedule = linkedSetOf<String>()
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val sorted = sharedItemsFlow.value.sortedBy { it.orderIndex }
            val updated = sorted.map { item ->
                when {
                    item.status == QueueItemStatus.RUNNING -> {
                        resumedItems++
                        if (!item.runLater) jobIdsToSchedule.add(item.jobId)
                        item.copy(
                            status = QueueItemStatus.QUEUED,
                            phaseMessage = "Waiting to resume...",
                            isCoolingDown = false,
                            updatedAt = now
                        )
                    }
                    item.status == QueueItemStatus.QUEUED && !item.runLater -> {
                        jobIdsToSchedule.add(item.jobId)
                        item
                    }
                    else -> item
                }
            }
            if (enqueueWithWorkManager && jobIdsToSchedule.isNotEmpty()) {
                val workIds = jobIdsToSchedule.associateWith { jid -> scheduleJobWorker(jid) }
                val withIds = updated.map { item ->
                    if (item.status == QueueItemStatus.QUEUED && !item.runLater && workIds.containsKey(item.jobId)) {
                        item.copy(workRequestId = workIds[item.jobId] ?: item.workRequestId)
                    } else item
                }
                persistLocked(withIds)
            } else if (resumedItems > 0) {
                persistLocked(updated)
            }
        }
        return resumedItems
    }

    /**
     * Marks any previously active ([QueueItemStatus.RUNNING] or non-deferred [QueueItemStatus.QUEUED])
     * jobs stored in Room as [QueueItemStatus.INTERRUPTED].
     */
    fun markUnfinishedInterruptedOnStartup(
        reason: String = "Stopped before finishing (app closed or device restarted) — tap Retry"
    ): Int {
        var interruptedCount = 0
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val updated = sharedItemsFlow.value.map { item ->
                val isUnfinishedActive = item.status == QueueItemStatus.RUNNING ||
                    (item.status == QueueItemStatus.QUEUED && !item.runLater)
                if (isUnfinishedActive) {
                    interruptedCount++
                    item.copy(
                        status = QueueItemStatus.INTERRUPTED,
                        phaseMessage = "Interrupted — tap Retry",
                        errorMessage = item.errorMessage?.takeIf { it.isNotBlank() } ?: reason,
                        waitingReason = null,
                        isCoolingDown = false,
                        updatedAt = now
                    )
                } else {
                    item
                }
            }
            if (interruptedCount > 0) {
                persistLocked(updated)
            }
        }
        return interruptedCount
    }

    /**
     * Re-schedules any remaining non-deferred [QueueItemStatus.QUEUED] jobs onto
     * [UNIQUE_EXPORT_CHAIN] using [ExistingWorkPolicy.REPLACE] for the new head so an earlier
     * worker failure does not cascade-fail subsequent queued exports.
     */
    fun rescheduleRemainingQueuedJobsAfterFailure(failedJobId: String) {
        val remainingJobIds = synchronized(sharedLock) {
            sharedItemsFlow.value
                .filter { it.jobId != failedJobId && !it.runLater && it.status == QueueItemStatus.QUEUED }
                .sortedBy { it.orderIndex }
                .map { it.jobId }
                .distinct()
        }
        if (remainingJobIds.isEmpty()) return
        runCatching {
            val wm = WorkManager.getInstance(appContext)
            val newIds = mutableMapOf<String, String>()
            remainingJobIds.forEachIndexed { idx, jid ->
                val req = buildJobWorkRequest(jid)
                val policy = if (idx == 0) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND
                wm.enqueueUniqueWork(UNIQUE_EXPORT_CHAIN, policy, req)
                newIds[jid] = req.id.toString()
            }
            synchronized(sharedLock) {
                val updated = sharedItemsFlow.value.map { item ->
                    val wid = newIds[item.jobId]
                    if (wid != null && item.status == QueueItemStatus.QUEUED && !item.runLater) {
                        item.copy(workRequestId = wid)
                    } else item
                }
                persistLocked(updated)
            }
        }.onFailure { t ->
            AppErrorReporter.report(
                source = "ExportQueueRepository.rescheduleRemaining",
                throwable = t,
                userMessage = "Could not reschedule remaining queued exports: ${t.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = true
            )
        }
    }

    /**
     * Called from [ExportWorker.onStopped] when Android halts a running worker for a reason other
     * than explicit user cancellation. Marks any unfinished active items for [jobId] as [QueueItemStatus.INTERRUPTED].
     */
    fun markJobInterrupted(
        jobId: String,
        lastProgressPercent: Int = 0,
        reason: String = "Stopped by system before finishing — tap Retry"
    ): Boolean {
        var changed = false
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val updated = sharedItemsFlow.value.map { item ->
                val activeForJob = item.jobId == jobId &&
                    (item.status == QueueItemStatus.RUNNING || (item.status == QueueItemStatus.QUEUED && !item.runLater))
                if (activeForJob) {
                    changed = true
                    item.copy(
                        status = QueueItemStatus.INTERRUPTED,
                        progressPercent = maxOf(item.progressPercent, lastProgressPercent).coerceIn(0, 99),
                        phaseMessage = "Interrupted — tap Retry",
                        errorMessage = reason,
                        waitingReason = null,
                        isCoolingDown = false,
                        updatedAt = now
                    )
                } else {
                    item
                }
            }
            if (changed) {
                persistLocked(updated)
            }
        }
        return changed
    }

    internal fun buildJobWorkRequest(jobId: String): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<ExportWorker>()
            .setInputData(workDataOf(ExportWorker.KEY_JOB_ID to jobId))
            .setConstraints(Constraints.NONE)
            .addTag(WORK_TAG_ALL)
            .addTag(jobWorkTag(jobId))
            .build()

    internal fun buildClipQueueWorkRequest(
        itemId: String,
        jobId: String,
        clipId: String
    ): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<ExportQueueWorker>()
            .setInputData(
                workDataOf(
                    ExportQueueWorker.KEY_QUEUE_ITEM_ID to itemId,
                    ExportQueueWorker.KEY_JOB_ID to jobId,
                    ExportQueueWorker.KEY_CLIP_ID to clipId
                )
            )
            .setConstraints(Constraints.NONE)
            .addTag(WORK_TAG_ALL)
            .addTag(jobWorkTag(jobId))
            .addTag(clipWorkTag(clipId))
            .build()

    fun enqueueClipsWithExportQueueWorker(
        job: Job,
        clipsToQueue: List<Clip>,
        enqueueWithWorkManager: Boolean = true
    ): List<ExportQueueItem> {
        if (clipsToQueue.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val created = mutableListOf<ExportQueueItem>()

        synchronized(sharedLock) {
            val current = sharedItemsFlow.value.toMutableList()
            for (clip in clipsToQueue) {
                val existingActive = current.find {
                    it.jobId == job.id &&
                        it.clipId == clip.id &&
                        (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING)
                }
                if (existingActive != null) {
                    created.add(existingActive)
                    continue
                }
                val itemId = UUID.randomUUID().toString()
                val workReqId = if (enqueueWithWorkManager) {
                    scheduleClipQueueWorker(itemId = itemId, jobId = job.id, clipId = clip.id)
                } else {
                    null
                }
                val item = ExportQueueItem(
                    id = itemId,
                    jobId = job.id,
                    projectName = job.name.ifBlank { job.sourceName.substringBeforeLast(".") },
                    clipId = clip.id,
                    clipTitle = clip.title,
                    sourceUri = job.sourceUri,
                    sourceName = job.sourceName,
                    startMs = clip.startMs,
                    endMs = clip.endMs,
                    status = QueueItemStatus.QUEUED,
                    progressPercent = 0,
                    phaseMessage = "Queued",
                    workRequestId = workReqId,
                    runLater = false,
                    orderIndex = nextOrder(),
                    createdAt = now,
                    updatedAt = now
                )
                current.add(item)
                created.add(item)
            }
            persistLocked(current)
        }
        return created
    }

    private fun scheduleClipQueueWorker(
        itemId: String,
        jobId: String,
        clipId: String
    ): String? {
        return try {
            val wm = WorkManager.getInstance(appContext)
            val req = buildClipQueueWorkRequest(itemId = itemId, jobId = jobId, clipId = clipId)
            val chainInfos = runCatching {
                wm.getWorkInfosForUniqueWork(UNIQUE_EXPORT_CHAIN).get()
            }.getOrNull().orEmpty()
            val chainDead = chainInfos.isNotEmpty() && chainInfos.all {
                it.state == WorkInfo.State.FAILED || it.state == WorkInfo.State.CANCELLED
            }
            val policy = if (chainDead) {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            } else {
                ExistingWorkPolicy.APPEND
            }
            wm.enqueueUniqueWork(
                UNIQUE_EXPORT_CHAIN,
                policy,
                req
            )
            req.id.toString()
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "ExportQueueRepository.scheduleClipQueueWorker",
                throwable = t,
                userMessage = "Could not schedule clip export: ${t.localizedMessage}",
                severity = AppErrorSeverity.ERROR,
                showBanner = true
            )
            null
        }
    }

    private fun scheduleJobWorker(jobId: String): String? {
        return try {
            val wm = WorkManager.getInstance(appContext)
            // Avoid double-scheduling an already pending/running request for this jobId
            val existingJobWork = runCatching {
                wm.getWorkInfosByTag(jobWorkTag(jobId)).get()
            }.getOrNull().orEmpty().firstOrNull {
                it.state == WorkInfo.State.ENQUEUED ||
                    it.state == WorkInfo.State.RUNNING ||
                    it.state == WorkInfo.State.BLOCKED
            }
            if (existingJobWork != null) {
                return existingJobWork.id.toString()
            }

            val req = buildJobWorkRequest(jobId)
            val chainInfos = runCatching {
                wm.getWorkInfosForUniqueWork(UNIQUE_EXPORT_CHAIN).get()
            }.getOrNull().orEmpty()
            val chainDead = chainInfos.isNotEmpty() && chainInfos.all {
                it.state == WorkInfo.State.FAILED || it.state == WorkInfo.State.CANCELLED
            }
            val policy = if (chainDead) {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            } else {
                ExistingWorkPolicy.APPEND
            }
            wm.enqueueUniqueWork(
                UNIQUE_EXPORT_CHAIN,
                policy,
                req
            )
            req.id.toString()
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "ExportQueueRepository.scheduleJobWorker",
                throwable = t,
                userMessage = "Could not schedule background export: ${t.localizedMessage}",
                severity = AppErrorSeverity.ERROR,
                showBanner = true
            )
            null
        }
    }

    fun getItem(itemId: String): ExportQueueItem? {
        synchronized(sharedLock) {
            return sharedItemsFlow.value.find { it.id == itemId }
        }
    }

    fun isJobCancelledOrDeferred(jobId: String): Boolean {
        synchronized(sharedLock) {
            val jobItems = sharedItemsFlow.value.filter { it.jobId == jobId }
            if (jobItems.isEmpty()) return false
            val active = jobItems.filter { it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING }
            if (active.isEmpty()) return true
            return active.all { it.runLater }
        }
    }

    fun isJobExplicitlyCancelled(jobId: String): Boolean {
        synchronized(sharedLock) {
            val jobItems = sharedItemsFlow.value.filter { it.jobId == jobId }
            if (jobItems.isEmpty()) return false
            val hasActive = jobItems.any { it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING }
            val hasCancelled = jobItems.any { it.status == QueueItemStatus.CANCELLED }
            return !hasActive && hasCancelled
        }
    }

    fun isHeadOfFifoQueue(jobId: String): Boolean {
        synchronized(sharedLock) {
            val nextActive = sharedItemsFlow.value
                .filter { !it.runLater && (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING) }
                .minByOrNull { it.orderIndex }
            return nextActive == null || nextActive.jobId == jobId
        }
    }

    fun hasMoreQueuedWorkAfter(jobId: String): Boolean {
        synchronized(sharedLock) {
            return sharedItemsFlow.value.any {
                it.jobId != jobId && !it.runLater && it.status == QueueItemStatus.QUEUED
            }
        }
    }

    fun ensureActiveItemsForJob(job: Job): List<ExportQueueItem> {
        synchronized(sharedLock) {
            val existing = sharedItemsFlow.value.filter { it.jobId == job.id }
            val active = existing
                .filter { !it.runLater && (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING) }
                .sortedBy { it.orderIndex }
            if (existing.isNotEmpty()) {
                return active
            }
            val now = System.currentTimeMillis()
            val created = job.clips.map { clip ->
                ExportQueueItem(
                    id = UUID.randomUUID().toString(),
                    jobId = job.id,
                    projectName = job.name.ifBlank { job.sourceName.substringBeforeLast(".") },
                    clipId = clip.id,
                    clipTitle = clip.title,
                    sourceUri = job.sourceUri,
                    sourceName = job.sourceName,
                    startMs = clip.startMs,
                    endMs = clip.endMs,
                    status = QueueItemStatus.QUEUED,
                    progressPercent = 0,
                    phaseMessage = "Waiting",
                    runLater = false,
                    orderIndex = nextOrder(),
                    createdAt = now,
                    updatedAt = now
                )
            }
            persistLocked(sharedItemsFlow.value + created)
            return created
        }
    }

    fun updateItemProgress(
        itemId: String,
        status: QueueItemStatus,
        progressPercent: Int,
        phaseMessage: String,
        errorMessage: String? = null,
        isCoolingDown: Boolean = false
    ) {
        updateItemOutput(
            itemId = itemId,
            status = status,
            progressPercent = progressPercent,
            phaseMessage = phaseMessage,
            errorMessage = errorMessage,
            isCoolingDown = isCoolingDown
        )
    }

    fun updateItemOutput(
        itemId: String,
        status: QueueItemStatus,
        progressPercent: Int,
        phaseMessage: String,
        outputUriString: String? = null,
        outputFilePath: String? = null,
        outputDisplayName: String? = null,
        savedLocation: String? = null,
        errorMessage: String? = null,
        isCoolingDown: Boolean = false
    ) {
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val next = sharedItemsFlow.value.map { item ->
                if (item.id == itemId) {
                    item.copy(
                        status = status,
                        progressPercent = progressPercent.coerceIn(0, 100),
                        phaseMessage = phaseMessage,
                        outputUriString = outputUriString ?: item.outputUriString,
                        outputFilePath = outputFilePath ?: item.outputFilePath,
                        outputDisplayName = outputDisplayName ?: item.outputDisplayName,
                        savedLocation = savedLocation ?: item.savedLocation,
                        errorMessage = errorMessage,
                        isCoolingDown = isCoolingDown,
                        updatedAt = now
                    )
                } else item
            }
            persistLocked(next)
        }
    }

    fun failAllActiveForJob(jobId: String, errorMessage: String) {
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val next = sharedItemsFlow.value.map { item ->
                if (item.jobId == jobId && !item.runLater &&
                    (item.status == QueueItemStatus.QUEUED || item.status == QueueItemStatus.RUNNING)
                ) {
                    item.copy(
                        status = QueueItemStatus.FAILED,
                        progressPercent = 0,
                        phaseMessage = "Failed",
                        errorMessage = errorMessage,
                        waitingReason = null,
                        isCoolingDown = false,
                        updatedAt = now
                    )
                } else item
            }
            persistLocked(next)
        }
    }

    fun cancelActiveForJob(jobId: String) {
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val next = sharedItemsFlow.value.map { item ->
                if (item.jobId == jobId && !item.runLater &&
                    (item.status == QueueItemStatus.QUEUED || itStatusIsActive(item))
                ) {
                    item.copy(
                        status = QueueItemStatus.CANCELLED,
                        progressPercent = 0,
                        phaseMessage = "Cancelled",
                        errorMessage = null,
                        waitingReason = null,
                        isCoolingDown = false,
                        updatedAt = now
                    )
                } else item
            }
            persistLocked(next)
        }
    }

    private fun itStatusIsActive(item: ExportQueueItem): Boolean =
        item.status == QueueItemStatus.QUEUED || item.status == QueueItemStatus.RUNNING

    fun cancelItem(itemId: String) {
        var shouldCancelWorkerJobId: String? = null
        var remainingActiveJobs = emptyList<String>()
        synchronized(sharedLock) {
            val target = sharedItemsFlow.value.find { it.id == itemId }
            val now = System.currentTimeMillis()
            val next = sharedItemsFlow.value.map { item ->
                if (item.id == itemId) {
                    item.copy(
                        status = QueueItemStatus.CANCELLED,
                        progressPercent = 0,
                        phaseMessage = "Cancelled",
                        errorMessage = null,
                        waitingReason = null,
                        isCoolingDown = false,
                        runLater = false,
                        updatedAt = now
                    )
                } else item
            }
            persistLocked(next)
            target?.let { t ->
                val remainingForJob = next.any {
                    it.jobId == t.jobId && !it.runLater &&
                        (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING)
                }
                if (!remainingForJob && t.status == QueueItemStatus.RUNNING) {
                    shouldCancelWorkerJobId = t.jobId
                    remainingActiveJobs = next
                        .filter { it.jobId != t.jobId && !it.runLater && it.status == QueueItemStatus.QUEUED }
                        .sortedBy { it.orderIndex }
                        .map { it.jobId }
                        .distinct()
                }
            }
        }
        if (shouldCancelWorkerJobId != null) {
            runCatching {
                WorkManager.getInstance(appContext).cancelAllWorkByTag(jobWorkTag(shouldCancelWorkerJobId!!))
            }.onFailure { t ->
                AppErrorReporter.report(
                    source = "ExportQueueRepository.cancelWork",
                    throwable = t,
                    userMessage = "Could not cancel background export worker: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
            // If cancelling the running head of the APPEND chain cancelled downstream queued nodes,
            // ensure remaining non-deferred queued jobs are still scheduled in the unique chain.
            for (jid in remainingActiveJobs) {
                scheduleJobWorker(jid)
            }
        }
    }

    fun retryItem(itemId: String, enqueueWithWorkManager: Boolean = true) {
        val target = synchronized(sharedLock) {
            sharedItemsFlow.value.find { it.id == itemId }
        } ?: return

        val newWorkId = if (enqueueWithWorkManager) scheduleJobWorker(target.jobId) else target.workRequestId
        synchronized(sharedLock) {
            val now = System.currentTimeMillis()
            val next = sharedItemsFlow.value.map { item ->
                if (item.id == itemId) {
                    item.copy(
                        status = QueueItemStatus.QUEUED,
                        progressPercent = 0,
                        phaseMessage = "Waiting",
                        errorMessage = null,
                        runLater = false,
                        isCoolingDown = false,
                        workRequestId = newWorkId,
                        orderIndex = nextOrder(),
                        updatedAt = now
                    )
                } else item
            }
            persistLocked(next)
        }
    }

    fun removeItem(itemId: String) {
        val target = synchronized(sharedLock) { sharedItemsFlow.value.find { it.id == itemId } }
        if (target?.status == QueueItemStatus.QUEUED || target?.status == QueueItemStatus.RUNNING) {
            cancelItem(itemId)
        }
        synchronized(sharedLock) {
            persistLocked(sharedItemsFlow.value.filterNot { it.id == itemId })
        }
    }

    fun clearFinished() {
        synchronized(sharedLock) {
            persistLocked(
                sharedItemsFlow.value.filter {
                    it.status == QueueItemStatus.QUEUED ||
                        it.status == QueueItemStatus.RUNNING ||
                        it.status == QueueItemStatus.INTERRUPTED
                }
            )
        }
    }

    companion object {
        const val WORK_TAG_ALL = "clip_farm_export_queue"
        const val UNIQUE_EXPORT_CHAIN = "clip_farm_export_chain"
        fun jobWorkTag(jobId: String): String = "clip_export_$jobId"
        fun clipWorkTag(clipId: String): String = "clip_export_clip_$clipId"

        private val sharedLock = Any()
        private val sharedItemsFlow = MutableStateFlow<List<ExportQueueItem>>(emptyList())

        fun clearInMemoryForTests() {
            synchronized(sharedLock) {
                sharedItemsFlow.value = emptyList()
                orderCounter.set(1L)
            }
        }
    }
}
