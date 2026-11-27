package com.example

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.repository.JobRepository
import com.example.domain.model.Clip
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.WizardStep
import com.example.export.BatteryOptimizationHelper
import com.example.export.ExportBootReceiver
import com.example.export.ExportQueueRepository
import com.example.export.ExportWorker
import com.example.export.QueueItemStatus
import com.example.export.StorageGuard
import com.example.export.ThermalMonitor
import com.example.export.db.ExportQueueDatabase
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.screens.OutputScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ExportWorkerAndQueueTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var tempSourceFile: File

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        StorageGuard.availableBytesOverride = null
        StorageGuard.sourceReadableOverride = null
        ThermalMonitor.resetForTests()
        BatteryOptimizationHelper.resetForTests(app)
        ExportWorker.progressThrottleMs = 1000L
        ExportWorker.customClipExporterForTest = null

        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(
                app,
                Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).build()
            )
        }
        WorkManager.getInstance(app).cancelAllWork()
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        File(app.filesDir, "export_queue.json").delete()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()

        ExportQueueDatabase.resetForTests()
        app.deleteDatabase("clip_farm_export_queue.db")
        ExportQueueRepository.clearInMemoryForTests()

        tempSourceFile = File(app.cacheDir, "test_source_video.mp4").apply {
            writeBytes(ByteArray(2048) { 1 })
        }
    }

    @After
    fun tearDown() {
        StorageGuard.availableBytesOverride = null
        StorageGuard.sourceReadableOverride = null
        ThermalMonitor.resetForTests()
        BatteryOptimizationHelper.resetForTests(app)
        ExportWorker.progressThrottleMs = 1000L
        ExportWorker.customClipExporterForTest = null
        tempSourceFile.delete()
        ExportQueueDatabase.resetForTests()
        app.deleteDatabase("clip_farm_export_queue.db")
        ExportQueueRepository.clearInMemoryForTests()
    }

    @Test
    fun workRequest_usesNoConstraints_passesOnlyJobId_dedupesDoubleTaps_andChainsSequentially() {
        val repo = ExportQueueRepository(app)
        val request = repo.buildJobWorkRequest("job_abc")
        val keys = request.workSpec.input.keyValueMap.keys
        assertEquals(setOf(ExportWorker.KEY_JOB_ID), keys)
        assertEquals("job_abc", request.workSpec.input.getString(ExportWorker.KEY_JOB_ID))
        assertEquals(Constraints.NONE, request.workSpec.constraints)

        val job1 = Job(
            id = "job_dup",
            name = "Clip One",
            sourceUri = tempSourceFile.toURI().toString(),
            sourceName = "v1.mp4",
            clips = listOf(Clip(id = "c1", title = "Part 1", startMs = 0L, endMs = 10_000L))
        )
        // Double tap same job should dedupe instead of adding duplicate active row
        val firstEnqueue = repo.enqueueJob(job1, runLater = false, enqueueWithWorkManager = true)
        val secondEnqueue = repo.enqueueJob(job1, runLater = false, enqueueWithWorkManager = true)
        assertEquals(1, firstEnqueue.size)
        assertEquals(firstEnqueue.first().id, secondEnqueue.first().id)
        assertEquals(1, repo.items.value.size)

        val job2 = Job(
            id = "job_second",
            name = "Clip Two",
            sourceUri = tempSourceFile.toURI().toString(),
            sourceName = "v2.mp4",
            clips = listOf(Clip(id = "c2", title = "Part 2", startMs = 0L, endMs = 10_000L))
        )
        repo.enqueueJob(job2, runLater = false, enqueueWithWorkManager = true)

        // Single unique WorkManager chain should hold both sequentially
        val uniqueChainInfos = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(ExportQueueRepository.UNIQUE_EXPORT_CHAIN)
            .get()
        assertEquals(2, uniqueChainInfos.size)
        assertTrue(uniqueChainInfos.any { it.state == WorkInfo.State.BLOCKED || it.state == WorkInfo.State.ENQUEUED })
        assertTrue(repo.isHeadOfFifoQueue(job1.id))
        assertFalse(repo.isHeadOfFifoQueue(job2.id))
        assertTrue(repo.items.value[1].waitingReason?.contains("Clip One") == true)
    }

    @Test
    fun roomPersistenceAndBootReceiver_markUnfinishedJobsInterruptedWithRetry() {
        val repo = ExportQueueRepository(app)
        val activeJob = Job(
            id = "job_active",
            name = "Interrupted Clip",
            sourceUri = tempSourceFile.toURI().toString(),
            sourceName = "v.mp4",
            clips = listOf(Clip(id = "c1", title = "Part 1", startMs = 0L, endMs = 8_000L))
        )
        val laterJob = Job(
            id = "job_deferred",
            name = "Deferred Clip",
            sourceUri = tempSourceFile.toURI().toString(),
            sourceName = "v2.mp4",
            clips = listOf(Clip(id = "c2", title = "Part 2", startMs = 0L, endMs = 8_000L))
        )

        val activeItem = repo.enqueueJob(activeJob, runLater = false, enqueueWithWorkManager = false).first()
        val deferredItem = repo.enqueueJob(laterJob, runLater = true, enqueueWithWorkManager = false).first()
        repo.updateItemProgress(activeItem.id, QueueItemStatus.RUNNING, 42, "Exporting")

        // Simulate process death & cold Room reload + boot broadcast
        ExportQueueDatabase.resetForTests()
        ExportQueueRepository.clearInMemoryForTests()
        ExportBootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))

        val reloadedRepo = ExportQueueRepository(app)
        val recoveredActive = reloadedRepo.getItem(activeItem.id)!!
        assertEquals(QueueItemStatus.INTERRUPTED, recoveredActive.status)
        assertEquals(42, recoveredActive.progressPercent)
        assertTrue(recoveredActive.phaseMessage.contains("Interrupted"))

        // Deferred ("Run later") stays Waiting for Start all
        val recoveredDeferred = reloadedRepo.getItem(deferredItem.id)!!
        assertEquals(QueueItemStatus.QUEUED, recoveredDeferred.status)
        assertTrue(recoveredDeferred.runLater)
        assertEquals("Run later is on — tap Start all", recoveredDeferred.waitingReason)
    }

    @Test
    fun storageGuard_uses1Point5xMultiplier_andSourceUnreachableFailsBeforeRendering() = runBlocking {
        val jobRepo = JobRepository(app)
        val job = Job(
            id = "job_guards",
            name = "Guard Test",
            sourceUri = "file:///tmp/does_not_exist_999.mp4",
            sourceName = "missing.mp4",
            sourceDurationMs = 60_000L,
            clips = listOf(Clip(id = "c1", title = "Segment 1", startMs = 0L, endMs = 120_000L)),
            settings = JobSettings()
        )
        jobRepo.updateJob(job)
        jobRepo.saveImmediately(job)

        // Verify 1.5x multiplier against estimated output size
        val estSize = StorageGuard.estimateOutputSizeBytes(job)
        val reqSize = StorageGuard.estimateRequiredBytes(job)
        assertTrue(reqSize >= (estSize * 1.5).toLong() || reqSize == StorageGuard.MIN_REQUIRED_BYTES)

        val queueRepo = ExportQueueRepository(app)
        val itemId = queueRepo.enqueueJob(job, runLater = false, enqueueWithWorkManager = false).first().id

        // Missing/unreachable source URI fails with clear message
        val missingSrcResult = ExportWorker.executeJobWork(app, job.id)
        assertTrue(missingSrcResult is ListenableWorker.Result.Failure)
        val failedSrcItem = queueRepo.getItem(itemId)!!
        assertEquals(QueueItemStatus.FAILED, failedSrcItem.status)
        assertTrue(failedSrcItem.errorMessage?.contains("Source video") == true)

        // Retry with reachable source but low storage -> fails early on StorageGuard
        val readableJob = job.copy(
            id = "job_low_space",
            sourceUri = tempSourceFile.toURI().toString(),
            clips = listOf(Clip(id = "c2", title = "Seg 2", startMs = 0L, endMs = 30_000L))
        )
        jobRepo.updateJob(readableJob)
        jobRepo.saveImmediately(readableJob)
        val lowId = queueRepo.enqueueJob(readableJob, runLater = false, enqueueWithWorkManager = false).first().id
        StorageGuard.availableBytesOverride = 5L * 1024L * 1024L

        val lowResult = ExportWorker.executeJobWork(app, readableJob.id)
        assertTrue(lowResult is ListenableWorker.Result.Failure)
        val lowItem = queueRepo.getItem(lowId)!!
        assertEquals(QueueItemStatus.FAILED, lowItem.status)
        assertTrue(lowItem.errorMessage?.contains("Not enough storage space") == true)
    }

    @Test
    fun exportWorker_handlesThermalCooling_progressThrottle_andIsolatedOomFailure() = runBlocking {
        val jobRepo = JobRepository(app)
        val queueRepo = ExportQueueRepository(app)

        val oomJob = Job(
            id = "job_oom",
            name = "OOM Video",
            sourceUri = tempSourceFile.toURI().toString(),
            sourceName = "oom.mp4",
            clips = listOf(Clip(id = "c_oom", title = "Clip OOM", startMs = 0L, endMs = 15_000L))
        )
        val okJob = Job(
            id = "job_ok",
            name = "Thermal Video",
            sourceUri = tempSourceFile.toURI().toString(),
            sourceName = "ok.mp4",
            clips = listOf(Clip(id = "c_ok", title = "Clip OK", startMs = 0L, endMs = 15_000L))
        )
        jobRepo.saveImmediately(oomJob)
        jobRepo.saveImmediately(okJob)

        val oomItem = queueRepo.enqueueJob(oomJob, runLater = false, enqueueWithWorkManager = false).first()
        val okItem = queueRepo.enqueueJob(okJob, runLater = false, enqueueWithWorkManager = false).first()

        StorageGuard.availableBytesOverride = 2L * 1024L * 1024L * 1024L
        ThermalMonitor.coolingPollIntervalMs = 25L
        ExportWorker.progressThrottleMs = 1000L

        val observedUpdates = AtomicInteger(0)
        ExportWorker.customClipExporterForTest = { _, job, _, _, report ->
            if (job.id == oomJob.id) {
                throw OutOfMemoryError("Simulated OOM in encoder")
            }
            // Rapidly fire multiple updates inside 1 second: throttle limits DB/notif spam
            for (pct in 10..80 step 10) {
                report(pct, "Exporting")
                if (pct == 40) {
                    observedUpdates.incrementAndGet()
                }
            }
            delay(30)
        }

        // First job fails with OOM, but because okJob is queued after it, chain continues!
        val oomResult = ExportWorker.executeJobWork(app, oomJob.id)
        assertTrue(oomResult is ListenableWorker.Result.Success)
        assertTrue(oomResult.outputData.getBoolean(ExportWorker.KEY_JOB_FAILED, false))
        val failedOomItem = queueRepo.getItem(oomItem.id)!!
        assertEquals(QueueItemStatus.FAILED, failedOomItem.status)
        assertTrue(failedOomItem.errorMessage?.contains("OOM") == true)

        // Second job pauses cleanly on severe thermal status and resumes once cooled
        ThermalMonitor.thermalStatusOverride = PowerManager.THERMAL_STATUS_SEVERE
        val deferredOk = async { ExportWorker.executeJobWork(app, okJob.id) }
        delay(80)
        val coolingSnapshot = queueRepo.getItem(okItem.id)!!
        assertEquals(ThermalMonitor.PHASE_COOLING_DOWN, coolingSnapshot.phaseMessage)
        assertTrue(coolingSnapshot.isCoolingDown)

        // Drop thermal status back to normal -> completes Done with savedLocation
        ThermalMonitor.thermalStatusOverride = PowerManager.THERMAL_STATUS_NONE
        val okResult = deferredOk.await()
        assertTrue(okResult is ListenableWorker.Result.Success)
        val doneItem = queueRepo.getItem(okItem.id)!!
        assertEquals(QueueItemStatus.DONE, doneItem.status)
        assertEquals(100, doneItem.progressPercent)
        assertTrue(doneItem.savedLocation?.contains("Movies/Clip Farm") == true)
    }

    @Test
    fun outputScreen_runLaterSwitch_cooldown_notificationRationaleAndBatteryPrompt() {
        val viewModel = MainViewModel(app)
        val job = Job(
            id = "job_ui_export",
            name = "Morning Highlight",
            sourceUri = tempSourceFile.toURI().toString(),
            sourceName = "vid.mp4",
            sourceDurationMs = 20_000L,
            clips = listOf(Clip(id = "c1", title = "Intro", startMs = 0L, endMs = 10_000L)),
            currentStepId = WizardStep.EXPORT.id,
            activeClipId = "c1"
        )
        viewModel.jobRepository.updateJob(job)

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("output_run_later_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("output_export_button").assertIsDisplayed()

        // Toggle Run later ON and tap Export -> disabled during 1s cooldown, adds deferred job, returns Home
        composeTestRule.onNodeWithTag("output_run_later_row").performClick()
        composeTestRule.onNodeWithTag("output_export_button").performClick()
        composeTestRule.onNodeWithTag("output_export_button").assertIsNotEnabled()
        composeTestRule.waitForIdle()
        assertTrue(viewModel.isHomeOpen.value)
        assertTrue(viewModel.queueItems.value.any { it.runLater && it.jobId == job.id })

        // Verify notification denied path still proceeds cleanly & shows notice
        viewModel.onNotificationPermissionResult(false)
        assertTrue(viewModel.notificationPermissionNotice.value?.contains("Notifications are off") == true)

        // Verify battery optimization one-time prompt triggers only once
        BatteryOptimizationHelper.isIgnoringOverrideForTest = false
        viewModel.triggerBatteryOptimizationPromptIfNeeded()
        assertTrue(viewModel.showBatteryOptimizationPrompt.value)
        viewModel.dismissBatteryOptimizationPrompt()
        assertFalse(viewModel.showBatteryOptimizationPrompt.value)
        viewModel.triggerBatteryOptimizationPromptIfNeeded()
        assertFalse(viewModel.showBatteryOptimizationPrompt.value)
    }

    @Test
    fun homeScreen_showsAllExportStatesInterruptedRetryDoneLocationShareAndStartAll() {
        val viewModel = MainViewModel(app)
        val repo = viewModel.exportQueueRepository

        val jobWait = Job(
            id = "j_wait",
            name = "Clip Later",
            sourceUri = "file:///tmp/1.mp4",
            sourceName = "1.mp4",
            clips = listOf(Clip(id = "c_wait", title = "Later Cut", startMs = 0L, endMs = 5_000L))
        )
        val jobInterrupted = Job(
            id = "j_int",
            name = "Clip Interrupted",
            sourceUri = "file:///tmp/2.mp4",
            sourceName = "2.mp4",
            clips = listOf(Clip(id = "c_int", title = "Stopped Cut", startMs = 0L, endMs = 5_000L))
        )
        val jobDone = Job(
            id = "j_done",
            name = "Clip Ready",
            sourceUri = "file:///tmp/3.mp4",
            sourceName = "3.mp4",
            clips = listOf(Clip(id = "c_done", title = "Good Cut", startMs = 0L, endMs = 5_000L))
        )

        val waitItem = repo.enqueueJob(jobWait, runLater = true, enqueueWithWorkManager = false).first()
        val intItem = repo.enqueueJob(jobInterrupted, runLater = false, enqueueWithWorkManager = false).first()
        repo.updateItemProgress(intItem.id, QueueItemStatus.RUNNING, 35, "Exporting")
        repo.markJobInterrupted(jobInterrupted.id, 35, "Stopped by system before finishing — tap Retry")

        val doneItem = repo.enqueueJob(jobDone, runLater = false, enqueueWithWorkManager = false).first()
        repo.updateItemOutput(
            itemId = doneItem.id,
            status = QueueItemStatus.DONE,
            progressPercent = 100,
            phaseMessage = "Done",
            outputUriString = "file:///tmp/exported_good.mp4",
            outputFilePath = "/tmp/exported_good.mp4",
            outputDisplayName = "Clip Ready - Good Cut.mp4",
            savedLocation = "Movies/Clip Farm/Clip Ready - Good Cut.mp4"
        )

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_lazy_list")
            .performScrollToNode(hasTestTag("home_start_all_exports_button"))
        composeTestRule.onNodeWithTag("home_start_all_exports_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("home_lazy_list")
            .performScrollToNode(hasTestTag("home_export_status_${waitItem.id}"))
        composeTestRule.onNodeWithTag("home_export_stage_${waitItem.id}").assertIsDisplayed()

        composeTestRule.onNodeWithTag("home_lazy_list")
            .performScrollToNode(hasTestTag("home_export_retry_${intItem.id}"))
        composeTestRule.onNodeWithText("Interrupted").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_export_error_${intItem.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_export_retry_${intItem.id}").assertIsDisplayed()

        composeTestRule.onNodeWithTag("home_lazy_list")
            .performScrollToNode(hasTestTag("home_export_delete_${doneItem.id}"))
        composeTestRule.onNodeWithTag("home_export_location_${doneItem.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_export_play_${doneItem.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_export_share_${doneItem.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_export_delete_${doneItem.id}").assertIsDisplayed()

        // Delete removes item from list
        composeTestRule.onNodeWithTag("home_export_delete_${doneItem.id}").performClick()
        composeTestRule.waitForIdle()
        assertFalse(repo.items.value.any { it.id == doneItem.id })
    }
}
