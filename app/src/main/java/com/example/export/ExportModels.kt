package com.example.export

import com.example.domain.model.RenderedOutput

enum class RenderPhase(val label: String) {
    PREPARING("Preparing"),
    RENDERING("Rendering")
}

data class ExportResult(
    val clipId: String,
    val title: String,
    val outputs: List<RenderedOutput> = emptyList(),
    val renderedSettingsHash: String? = null,
    val durationMs: Long = 0L,
    val isSuccess: Boolean = false,
    val errorMessage: String? = null
) {
    val uriString: String? get() = outputs.firstOrNull()?.uriString
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Progress(
        val currentClipIndex: Int,
        val totalClips: Int,
        val currentClipId: String,
        val currentClipTitle: String,
        val phase: RenderPhase,
        val clipProgressPercent: Int,
        val totalProgressPercent: Int,
        val statusMessage: String = ""
    ) : ExportState
    data class Completed(val results: List<ExportResult>) : ExportState
    data object Cancelled : ExportState
    data class Error(val message: String) : ExportState
}
