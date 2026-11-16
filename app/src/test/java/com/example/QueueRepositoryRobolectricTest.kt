package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.QueueRepository
import com.example.domain.model.Clip
import com.example.domain.model.ClipPhase
import com.example.domain.model.Job
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.QueuedJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QueueRepositoryRobolectricTest {

    private lateinit var context: Context
    private lateinit var repo: QueueRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        repo = QueueRepository.getInstance(context)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
    }

    private fun makeDraftJob(id: String, name: String): Job {
        return Job(
            id = id,
            sourceUri = "content://media/external/video/$id",
            sourceName = "$name.mp4",
            sourceDurationMs = 30_000L,
            clips = listOf(
                Clip(id = "${id}_c1", title = "Clip 1", startMs = 0L, endMs = 8000L),
                Clip(id = "${id}_c2", title = "Clip 2", startMs = 10_000L, endMs = 18_000L)
            )
        )
    }

    @Test
    fun enqueueReorderPauseResumeCancelRetryAndEtaWorkCorrectly() {
        val j1 = repo.createQueuedJobFromDraft(makeDraftJob("job_1", "First"), QueueMode.REVIEW_FIRST)
        val j2 = repo.createQueuedJobFromDraft(makeDraftJob("job_2", "Second"), QueueMode.AUTO_EXPORT)

        repo.enqueue(j1)
        repo.enqueue(j2)

        assertEquals(listOf("job_1", "job_2"), repo.jobs.value.map { it.id })
        assertTrue("Expected positive ETA", repo.estimateRemainingMs() > 0L)

        // Reorder FIFO queue
        repo.reorder(0, 1)
        assertEquals(listOf("job_2", "job_1"), repo.jobs.value.map { it.id })

        // Pause & resume single job
        repo.pauseJob("job_2")
        assertEquals(QueueJobStatus.PAUSED, repo.jobs.value.first { it.id == "job_2" }.status)
        repo.resumeJob("job_2")
        assertEquals(QueueJobStatus.QUEUED, repo.jobs.value.first { it.id == "job_2" }.status)

        // Cancel marks job & non-done clips FAILED, retry resets them back to QUEUED/WAITING
        repo.cancelJob("job_1")
        val cancelled = repo.jobs.value.first { it.id == "job_1" }
        assertEquals(QueueJobStatus.FAILED, cancelled.status)
        assertTrue(cancelled.clipProgress.all { it.phase == ClipPhase.FAILED })

        repo.retryFailed("job_1")
        val retried = repo.jobs.value.first { it.id == "job_1" }
        assertEquals(QueueJobStatus.QUEUED, retried.status)
        assertTrue(retried.clipProgress.all { it.phase == ClipPhase.WAITING })
    }

    @Test
    fun recoverInterruptedJobsResetsActiveJobsAndInProgressClips() {
        val active = repo.createQueuedJobFromDraft(makeDraftJob("job_rec", "Interrupted"), QueueMode.AUTO_EXPORT).copy(
            status = QueueJobStatus.RENDERING
        )
        repo.enqueue(active)
        repo.updateClipProgress("job_rec", "job_rec_c1", ClipPhase.RENDERING, 62)

        val recovered = repo.recoverInterruptedJobs(cleanMediaStore = false)
        val recJob = recovered.first { it.id == "job_rec" }
        assertEquals(QueueJobStatus.QUEUED, recJob.status)
        assertEquals(ClipPhase.WAITING, recJob.clipProgress.first { it.clipId == "job_rec_c1" }.phase)
        assertEquals(0, recJob.clipProgress.first { it.clipId == "job_rec_c1" }.progressPct)
    }
}
