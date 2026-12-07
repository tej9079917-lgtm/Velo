package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.browser.DownloadedMediaItem
import com.example.browser.MediaQueueItem
import com.example.media.AudioDspState
import com.example.media.EqualizerPreset
import com.example.media.SubtitleStylePreset
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import kotlin.math.roundToInt

enum class RepeatQueueMode(val label: String) {
    OFF("Repeat Off"),
    ONE("Repeat One"),
    ALL("Repeat All")
}

enum class SleepTimerOption(val label: String, val minutes: Int) {
    OFF("Off", 0),
    MIN_10("10 min", 10),
    MIN_15("15 min", 15),
    MIN_30("30 min", 30),
    MIN_45("45 min", 45),
    MIN_60("60 min", 60),
    END_OF_TRACK("End of Track", -1)
}

@Composable
fun EqualizerAndBoostDialog(
    dspState: AudioDspState,
    onToggleEq: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandChanged: (bandIndex: Int, normalized: Float) -> Unit,
    onBassBoostChanged: (Int) -> Unit,
    onVolumeBoostChanged: (Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Equalizer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Audio Equalizer & Boost")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("5-Band Equalizer", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = dspState.eqEnabled,
                        onCheckedChange = onToggleEq,
                        modifier = Modifier.testTag("eq_enable_switch")
                    )
                }

                // Presets
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EqualizerPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = dspState.preset == preset && dspState.eqEnabled,
                            onClick = { onSelectPreset(preset) },
                            label = { Text(preset.label) }
                        )
                    }
                }

                // 5-band sliders
                dspState.bandLabels.forEachIndexed { idx, freqLabel ->
                    val norm = dspState.bandLevelsNormalized.getOrElse(idx) { 0f }
                    val dbText = "%+.0f dB".format(norm * 15f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = freqLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            modifier = Modifier.width(46.dp)
                        )
                        Slider(
                            value = norm,
                            onValueChange = { onBandChanged(idx, it) },
                            valueRange = -1f..1f,
                            enabled = dspState.eqEnabled,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = dbText,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            modifier = Modifier.width(44.dp)
                        )
                    }
                }

                // Bass Boost
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Bass Boost", style = MaterialTheme.typography.labelMedium)
                    Text(
                        "${dspState.bassBoostPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = dspState.bassBoostPercent.toFloat(),
                    onValueChange = { onBassBoostChanged(it.roundToInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier.fillMaxWidth().testTag("eq_bass_boost_slider")
                )

                // Software Loudness / Volume Boost up to 200%
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Volume Boost (Loudness)", style = MaterialTheme.typography.labelMedium)
                    Text(
                        "${dspState.volumeBoostPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = if (dspState.volumeBoostPercent > 100) ShieldEmerald else MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = dspState.volumeBoostPercent.toFloat(),
                    onValueChange = { onVolumeBoostChanged(it.roundToInt()) },
                    valueRange = 100f..200f,
                    modifier = Modifier.fillMaxWidth().testTag("eq_volume_boost_slider")
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            TextButton(onClick = onReset) { Text("Reset Flat") }
        }
    )
}

@Composable
fun SubtitleControlDialog(
    subtitleFileName: String?,
    cueCount: Int,
    subtitlesEnabled: Boolean,
    fontSizeSp: Float,
    stylePreset: SubtitleStylePreset,
    syncOffsetMs: Long,
    onPickSubtitleFile: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onFontSizeChanged: (Float) -> Unit,
    onStyleSelected: (SubtitleStylePreset) -> Unit,
    onSyncOffsetChanged: (Long) -> Unit,
    onClearSubtitles: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Subtitles (.SRT / .VTT)")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPickSubtitleFile,
                        modifier = Modifier.weight(1f).testTag("pick_subtitle_file_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Load .SRT / .VTT")
                    }
                    if (cueCount > 0) {
                        OutlinedButton(onClick = onClearSubtitles) {
                            Text("Clear")
                        }
                    }
                }

                if (subtitleFileName != null && cueCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = subtitleFileName,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$cueCount cues loaded",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ShieldEmerald
                                )
                            }
                            Switch(
                                checked = subtitlesEnabled,
                                onCheckedChange = onToggleEnabled
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Load any .srt or .vtt subtitle track from your device to display synchronized captions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Font Size
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Caption Size", style = MaterialTheme.typography.labelMedium)
                    Text("${fontSizeSp.roundToInt()} sp", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily)
                }
                Slider(
                    value = fontSizeSp,
                    onValueChange = onFontSizeChanged,
                    valueRange = 13f..30f,
                    modifier = Modifier.fillMaxWidth()
                )

                // Style Preset
                Text("Caption Style", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SubtitleStylePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = stylePreset == preset,
                            onClick = { onStyleSelected(preset) },
                            label = { Text(preset.label) }
                        )
                    }
                }

                // Sync Offset (-5s to +5s)
                val offsetSec = syncOffsetMs / 1000.0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Timing Sync Offset", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = "%+.2fs".format(offsetSec),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSyncOffsetChanged((syncOffsetMs - 250L).coerceAtLeast(-5000L)) },
                        modifier = Modifier.weight(1f)
                    ) { Text("-0.25s") }
                    OutlinedButton(
                        onClick = { onSyncOffsetChanged(0L) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Reset") }
                    OutlinedButton(
                        onClick = { onSyncOffsetChanged((syncOffsetMs + 250L).coerceAtMost(5000L)) },
                        modifier = Modifier.weight(1f)
                    ) { Text("+0.25s") }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
fun PlaylistQueueDialog(
    queue: List<MediaQueueItem>,
    currentIndex: Int,
    shuffleEnabled: Boolean,
    repeatMode: RepeatQueueMode,
    downloadedMedia: List<DownloadedMediaItem>,
    onPlayIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onAddLocalVideos: () -> Unit,
    onAddAllFormatVideos: () -> Unit,
    onAddLocalAudio: () -> Unit,
    onAddDownloadedItem: (DownloadedMediaItem) -> Unit,
    onDismiss: () -> Unit
) {
    val playableDownloads = remember(downloadedMedia) {
        downloadedMedia.filter { item ->
            val m = item.mimeType.lowercase()
            val f = item.formatLabel.uppercase()
            com.example.media.VideoFormatRegistry.isVideoSource(item.localPath, item.mimeType) ||
                com.example.media.VideoFormatRegistry.isVideoFormatBadge(f) ||
                m.startsWith("audio/") ||
                f in setOf("MP3", "M4A", "WAV", "OGG", "FLAC", "AAC", "OPUS")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Playlist Queue (${queue.size})") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = shuffleEnabled,
                        onClick = onToggleShuffle,
                        label = { Text("Shuffle") },
                        leadingIcon = { Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = repeatMode != RepeatQueueMode.OFF,
                        onClick = onCycleRepeat,
                        label = { Text(repeatMode.label) },
                        leadingIcon = {
                            Icon(
                                if (repeatMode == RepeatQueueMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onAddLocalVideos,
                        modifier = Modifier.weight(1f).testTag("queue_add_videos_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gallery", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onAddAllFormatVideos,
                        modifier = Modifier.weight(1f).testTag("queue_add_all_formats_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("All Files", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onAddLocalAudio,
                        modifier = Modifier.weight(1f).testTag("queue_add_audio_button")
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Music", maxLines = 1)
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(queue, key = { idx, item -> "${item.id}_$idx" }) { idx, item ->
                        val isCurrent = idx == currentIndex
                        Surface(
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlayIndex(idx) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isCurrent) Icons.Default.PlayArrow else if (item.isAudioOnly) Icons.Default.MusicNote else Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (item.isAudioOnly) "Audio" else "Video",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (queue.size > 1) {
                                    IconButton(
                                        onClick = { onRemoveIndex(idx) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove from queue", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                if (playableDownloads.isNotEmpty()) {
                    Text(
                        text = "Quick Add from Velo Downloads",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        playableDownloads.take(10).forEach { dl ->
                            FilterChip(
                                selected = queue.any { it.source == dl.localPath },
                                onClick = { onAddDownloadedItem(dl) },
                                label = {
                                    Text(
                                        dl.title.take(18),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun SleepTimerDialog(
    activeOption: SleepTimerOption,
    remainingSeconds: Int,
    onSelectOption: (SleepTimerOption) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Sleep Timer")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (activeOption != SleepTimerOption.OFF) {
                    val statusText = if (activeOption == SleepTimerOption.END_OF_TRACK) {
                        "Playback will pause at end of current track."
                    } else {
                        "Pausing in %02d:%02d".format(remainingSeconds / 60, remainingSeconds % 60)
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = ShieldEmerald
                    )
                }
                SleepTimerOption.entries.forEach { opt ->
                    TextButton(
                        onClick = {
                            onSelectOption(opt)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = opt.label + if (opt == activeOption) "  (Active)" else "",
                            fontWeight = if (opt == activeOption) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun SpeedControlDialog(
    currentSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val presets = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Playback Speed (${"%.2f".format(currentSpeed)}x)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Slider(
                    value = currentSpeed.coerceIn(0.25f, 3.0f),
                    onValueChange = { raw ->
                        val snapped = (raw * 20f).roundToInt() / 20f
                        onSpeedSelected(snapped.coerceIn(0.25f, 3.0f))
                    },
                    valueRange = 0.25f..3.0f,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { spd ->
                        FilterChip(
                            selected = kotlin.math.abs(currentSpeed - spd) < 0.03f,
                            onClick = {
                                onSpeedSelected(spd)
                                onDismiss()
                            },
                            label = { Text("${spd}x") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
fun OpenStreamUrlDialog(
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var urlInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Play Network Video / Audio Stream") },
        text = {
                OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                placeholder = { Text("https://.../video.mp4, .mkv, .webm, .m3u8, .mpd, .avi, .ts, .flv") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (urlInput.isNotBlank()) {
                        onOpenUrl(urlInput.trim())
                        onDismiss()
                    }
                }
            ) { Text("Play") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun FormatsAndCodecsDialog(
    activeStreamInfo: com.example.media.ActiveMediaStreamInfo?,
    onDismiss: () -> Unit
) {
    val codecProbes = remember { com.example.media.VideoFormatRegistry.deviceCodecProbe }
    val containers = remember { com.example.media.VideoFormatRegistry.containers }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Supported Video Formats & Codecs") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeStreamInfo != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Active Stream (${activeStreamInfo.engineLabel})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = buildString {
                                    append("Container: ${activeStreamInfo.containerName} (${activeStreamInfo.containerBadge})")
                                    activeStreamInfo.videoCodec?.let { append("\nVideo Codec: $it") }
                                    activeStreamInfo.audioCodec?.let { append("\nAudio Codec: $it") }
                                    activeStreamInfo.resolution?.let { append(" • $it") }
                                    activeStreamInfo.frameRateFps?.takeIf { it > 1f }?.let {
                                        append(" @ ${"%.1f".format(it)} fps")
                                    }
                                    activeStreamInfo.bitrateKbps?.takeIf { it > 0 }?.let {
                                        append(" • $it kbps")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFontFamily
                            )
                        }
                    }
                }

                Text(
                    text = "Key Video Codecs (Live Device Capability)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                codecProbes.forEach { probe ->
                    val badgeColor = when (probe.support) {
                        com.example.media.CodecDeviceSupport.HARDWARE -> ShieldEmerald
                        com.example.media.CodecDeviceSupport.SOFTWARE -> MaterialTheme.colorScheme.primary
                        com.example.media.CodecDeviceSupport.CONTAINER_OR_EXTERNAL -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = probe.spec.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = probe.support.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor
                                )
                            }
                            Text(
                                text = probe.spec.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "All 14 Video Container Families (29 Extensions)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                containers.forEach { spec ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = spec.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = spec.engineMode.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (spec.engineMode == com.example.media.VideoPlaybackEngineMode.COMPAT_FALLBACK) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        ShieldEmerald
                                    }
                                )
                            }
                            Text(
                                text = spec.extensions.joinToString("  ") { ".$it" },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = spec.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
fun RawYuvConfigDialog(
    currentPreset: com.example.media.RawYuvPreset,
    currentFps: Int,
    onSelectPreset: (com.example.media.RawYuvPreset) -> Unit,
    onSelectFps: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val fpsOptions = listOf(15, 24, 25, 30, 60)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Raw YUV420p Stream Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Uncompressed .yuv files do not store headers. Pick the stream resolution and frame rate:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Resolution (I420 / YUV420p)", style = MaterialTheme.typography.labelMedium)
                com.example.media.RawYuvFrameDecoder.STANDARD_PRESETS.forEach { preset ->
                    TextButton(
                        onClick = { onSelectPreset(preset) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = preset.label + if (preset.width == currentPreset.width && preset.height == currentPreset.height) "  (Active)" else "",
                            fontWeight = if (preset.width == currentPreset.width && preset.height == currentPreset.height) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                Text("Frame Rate (FPS)", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    fpsOptions.forEach { fps ->
                        FilterChip(
                            selected = currentFps == fps,
                            onClick = { onSelectFps(fps) },
                            label = { Text("${fps} fps") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

