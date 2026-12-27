package com.example.ui.screens.hook

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.PcmSound
import com.example.audio.SoundLibrary
import com.example.domain.model.Clip
import com.example.domain.model.DEFAULT_SFX_VOLUME
import com.example.domain.model.HookFlash
import com.example.domain.model.SoundCue
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

private fun secondsLabel(sec: Float) = String.format(Locale.US, "%.1fs", sec)

private fun preview(context: android.content.Context, id: String, volume: Float) {
    SoundLibrary.load(context, id)?.let { SoundLibrary.play(it, volume) }
}

/** Horizontal list of sounds; tapping one plays it and selects it. */
@Composable
private fun SoundChips(selectedId: String?, version: Int, volume: Float, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val sounds = remember(version) { SoundLibrary.list(context) }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        sounds.forEach { sound ->
            FilterChip(
                selected = sound.id == selectedId,
                onClick = {
                    preview(context, sound.id, volume)
                    onPick(sound.id)
                },
                label = { Text(sound.name, fontSize = 12.sp) },
                modifier = Modifier.testTag("sfx_chip_${sound.id}")
            )
        }
    }
}

@Composable
private fun VolumeRow(volume: Float, onChange: (Float) -> Unit) {
    Text("Volume ${(volume * 100).toInt()}%", fontSize = 12.sp, color = TextPrimary)
    Slider(value = volume, onValueChange = onChange, valueRange = 0f..1f)
}

@Composable
fun SfxTrayContent(
    clip: Clip,
    previewTimeMs: Long,
    clipDurationMs: Long,
    selectedCueId: String?,
    onSelectCue: (String?) -> Unit,
    onChangeCues: ((List<SoundCue>) -> List<SoundCue>) -> Unit
) {
    var version by remember { mutableIntStateOf(0) }
    var pickedId by remember { mutableStateOf<String?>(null) }
    var showImport by remember { mutableStateOf(false) }
    val selected = clip.soundCues.find { it.id == selectedCueId }
    val durationSec = clipDurationMs / 1000f
    val playheadSec = (previewTimeMs / 1000f).coerceIn(0f, durationSec)
    val words = clip.words.filter { !it.outsideClip && it.startMs in 0..clipDurationMs }

    fun edit(transform: (SoundCue) -> SoundCue) {
        val id = selected?.id ?: return
        onChangeCues { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
            .testTag("hook_sfx_tray"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            if (selected == null) "Tap a sound to hear it, then Add."
            else "Marker at ${secondsLabel(selected.startSec)}. Tap a sound to swap it.",
            fontSize = 11.sp, color = TextSecondary
        )
        SoundChips(selected?.soundId ?: pickedId, version, selected?.volume ?: DEFAULT_SFX_VOLUME) { id ->
            if (selected == null) pickedId = id else edit { it.copy(soundId = id) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (selected == null) {
                OutlinedButton(
                    enabled = pickedId != null,
                    onClick = {
                        val cue = SoundCue(soundId = pickedId!!, startSec = playheadSec)
                        onChangeCues { it + cue }
                        onSelectCue(cue.id)
                    },
                    modifier = Modifier.testTag("sfx_add_button")
                ) { Text("Add at ${secondsLabel(playheadSec)}", color = Accent) }
                OutlinedButton(onClick = { showImport = true }) { Text("Import", color = TextPrimary) }
            } else {
                OutlinedButton(onClick = { onSelectCue(null) }) { Text("Done", color = Accent) }
                OutlinedButton(onClick = { edit { it.copy(startSec = (it.startSec - 0.1f).coerceAtLeast(0f)) } }) {
                    Text("-0.1s", color = TextPrimary)
                }
                OutlinedButton(onClick = { edit { it.copy(startSec = (it.startSec + 0.1f).coerceAtMost(durationSec)) } }) {
                    Text("+0.1s", color = TextPrimary)
                }
                TextButton(onClick = {
                    onChangeCues { list -> list.filterNot { it.id == selected.id } }
                    onSelectCue(null)
                }) { Text("Delete", color = ErrorRed) }
            }
        }
        if (selected != null) {
            VolumeRow(selected.volume) { v -> edit { it.copy(volume = v) } }
            if (words.isNotEmpty()) {
                Text("Snap to a word", fontSize = 12.sp, color = TextPrimary)
                val nearest = words.indices.minByOrNull { abs(words[it].startMs / 1000f - selected.startSec) } ?: 0
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    words.subList((nearest - 3).coerceAtLeast(0), (nearest + 5).coerceAtMost(words.size)).forEach { word ->
                        val wordSec = word.startMs / 1000f
                        FilterChip(
                            selected = abs(wordSec - selected.startSec) < 0.02f,
                            onClick = { edit { it.copy(startSec = wordSec) } },
                            label = { Text(word.text, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }
    }

    if (showImport) {
        SoundImportDialog(onDismiss = { showImport = false }) { id ->
            version++
            pickedId = id
            showImport = false
        }
    }
}

/** Sound settings for the selected flash; the sound always moves with its flash. */
@Composable
fun FlashSoundRow(flash: HookFlash, onChange: (HookFlash) -> Unit) {
    var volume by remember(flash.id, flash.soundVolume) { mutableStateOf(flash.soundVolume) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (flash.soundId == null) "Flash sound: none" else "Flash sound", fontSize = 12.sp, color = TextPrimary)
        SoundChips(flash.soundId, 0, flash.soundVolume) { onChange(flash.copy(soundId = it)) }
        if (flash.soundId != null) {
            Text("Volume ${(volume * 100).toInt()}%", fontSize = 12.sp, color = TextPrimary)
            Slider(value = volume, onValueChange = { volume = it }, onValueChangeFinished = {
                onChange(flash.copy(soundVolume = volume))
            })
            TextButton(onClick = { onChange(flash.copy(soundId = null)) }) { Text("Remove sound", color = ErrorRed) }
        }
    }
}

/** Pick an audio file, trim it on a waveform timeline, name it and save it to the library. */
@Composable
fun SoundImportDialog(onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sound by remember { mutableStateOf<PcmSound?>(null) }
    var range by remember { mutableStateOf(0f..1f) }
    var name by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Choose an audio file from your phone.") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            message = "Reading file..."
            scope.launch {
                try {
                    val decoded = withContext(Dispatchers.IO) { SoundLibrary.decode(context, uri) }
                    sound = decoded
                    range = 0f..minOf(decoded.durationMs, SoundLibrary.MAX_SOUND_MS).toFloat()
                    message = "Drag the two handles to trim."
                } catch (e: Exception) {
                    message = "Couldn't read that file: ${e.localizedMessage ?: "unsupported audio"}"
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import a sound") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message, fontSize = 12.sp)
                OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }) { Text("Choose file") }
                val s = sound
                if (s != null) {
                    val total = s.durationMs.toFloat().coerceAtLeast(1f)
                    val peaks = remember(s) {
                        val step = (s.samples.size / 120).coerceAtLeast(1)
                        FloatArray(120) { bar ->
                            var peak = 0f
                            var i = bar * step
                            while (i < minOf((bar + 1) * step, s.samples.size)) {
                                peak = maxOf(peak, abs(s.samples[i]))
                                i++
                            }
                            peak
                        }
                    }
                    Canvas(modifier = Modifier.fillMaxWidth().height(56.dp).testTag("sfx_trim_timeline")) {
                        val barW = size.width / peaks.size
                        peaks.forEachIndexed { i, p ->
                            val ms = (i + 0.5f) / peaks.size * total
                            val half = (p * size.height / 2f).coerceAtLeast(1f)
                            val x = (i + 0.5f) * barW
                            drawLine(
                                color = if (ms in range) Accent else DividerColor,
                                start = Offset(x, size.height / 2f - half),
                                end = Offset(x, size.height / 2f + half),
                                strokeWidth = barW * 0.7f
                            )
                        }
                    }
                    RangeSlider(value = range, onValueChange = { range = it }, valueRange = 0f..total)
                    Text(
                        "${secondsLabel(range.start / 1000f)} to ${secondsLabel(range.endInclusive / 1000f)} (max 15s)",
                        fontSize = 12.sp
                    )
                    OutlinedButton(onClick = {
                        SoundLibrary.play(s, 1f, range.start.toLong(), range.endInclusive.toLong())
                    }) { Text("Play selection") }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = sound != null, onClick = {
                scope.launch {
                    try {
                        val saved = withContext(Dispatchers.IO) {
                            SoundLibrary.saveTrimmed(context, sound!!, range.start.toLong(), range.endInclusive.toLong(), name)
                        }
                        onSaved(saved.id)
                    } catch (e: Exception) {
                        message = "Couldn't save: ${e.localizedMessage}"
                    }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Library manager reachable from Settings: play, import and delete sounds. */
@Composable
fun SoundLibraryDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    var showImport by remember { mutableStateOf(false) }
    val sounds = remember(version) { SoundLibrary.list(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sound library") },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                sounds.forEach { sound ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { preview(context, sound.id, 1f) }) { Text("Play: ${sound.name}") }
                        if (!sound.builtIn) {
                            TextButton(onClick = {
                                SoundLibrary.delete(context, sound.id)
                                version++
                            }) { Text("Delete", color = ErrorRed) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showImport = true }) { Text("Import a sound") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )

    if (showImport) {
        SoundImportDialog(onDismiss = { showImport = false }) {
            version++
            showImport = false
        }
    }
}
