package com.example.export.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExportJobDao {

    @Query("SELECT * FROM export_jobs ORDER BY orderIndex ASC")
    fun observeAll(): Flow<List<ExportJobEntity>>

    @Query("SELECT * FROM export_jobs ORDER BY orderIndex ASC")
    fun getAllSync(): List<ExportJobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(item: ExportJobEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(items: List<ExportJobEntity>)

    @Query("DELETE FROM export_jobs WHERE id = :id")
    fun deleteById(id: String)

    @Query("DELETE FROM export_jobs")
    fun deleteAll()

    @Query("DELETE FROM export_jobs WHERE status IN ('DONE', 'FAILED', 'CANCELLED')")
    fun clearFinished()

    @Query(
        """
        UPDATE export_jobs
        SET status = 'INTERRUPTED',
            phaseMessage = 'Interrupted — tap Retry',
            waitingReason = NULL,
            isCoolingDown = 0,
            errorMessage = COALESCE(errorMessage, :reason),
            updatedAt = :updatedAt
        WHERE status = 'RUNNING' OR (status = 'QUEUED' AND runLater = 0)
        """
    )
    fun markUnfinishedActiveAsInterrupted(reason: String, updatedAt: Long)

    @Query(
        """
        UPDATE export_jobs
        SET status = 'INTERRUPTED',
            progressPercent = CASE WHEN :lastProgress > progressPercent THEN :lastProgress ELSE progressPercent END,
            phaseMessage = 'Interrupted — tap Retry',
            waitingReason = NULL,
            isCoolingDown = 0,
            errorMessage = :reason,
            updatedAt = :updatedAt
        WHERE jobId = :jobId AND (status = 'RUNNING' OR (status = 'QUEUED' AND runLater = 0))
        """
    )
    fun markJobAsInterrupted(jobId: String, lastProgress: Int, reason: String, updatedAt: Long)
}
