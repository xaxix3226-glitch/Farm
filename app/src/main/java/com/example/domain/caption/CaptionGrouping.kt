package com.example.domain.caption

import com.example.domain.model.DisplayMode
import com.example.domain.model.Word

typealias DerivedCaptionGroup = CaptionGroup

object CaptionGrouping {

    fun deriveGroups(words: List<Word>, mode: DisplayMode = DisplayMode.FEW_WORDS): List<DerivedCaptionGroup> {
        return if (mode == DisplayMode.ONE_WORD) {
            words.map { word ->
                CaptionGroup(
                    words = listOf(word),
                    startMs = word.startMs,
                    endMs = word.endMs,
                    lines = listOf(CaptionLine(listOf(word), word.text))
                )
            }
        } else {
            val template = BuiltInTemplates.CREATOR_CLEAN.copy(maxWords = 3)
            CaptionGrouper.group(words, template)
        }
    }

    fun findActiveGroup(groups: List<CaptionGroup>, timeMs: Long): CaptionGroup? {
        return CaptionGrouper.findActiveGroup(groups, timeMs)
    }
}
