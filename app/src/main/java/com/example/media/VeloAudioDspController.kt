package com.example.media

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import kotlin.math.roundToInt

enum class EqualizerPreset(
    val label: String,
    val normalizedBands: List<Float>
) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST("Bass Boost", listOf(0.75f, 0.55f, 0.10f, -0.05f, 0.15f)),
    CINEMA("Cinema", listOf(0.55f, 0.25f, 0.35f, 0.45f, 0.50f)),
    VOCAL("Vocal", listOf(-0.20f, 0.15f, 0.65f, 0.55f, 0.10f)),
    ROCK("Rock", listOf(0.55f, 0.30f, -0.15f, 0.35f, 0.60f)),
    POP("Pop", listOf(-0.10f, 0.35f, 0.50f, 0.35f, -0.10f)),
    CLASSICAL("Classical", listOf(0.45f, 0.25f, -0.10f, 0.30f, 0.50f)),
    NIGHT("Night Mode", listOf(-0.35f, 0.20f, 0.55f, 0.35f, -0.25f))
}

data class AudioDspState(
    val eqEnabled: Boolean = false,
    val preset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandLabels: List<String> = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz"),
    val bandLevelsNormalized: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val bassBoostPercent: Int = 0,
    val volumeBoostPercent: Int = 100
)

/**
 * Wraps Android's native Equalizer, BassBoost, and LoudnessEnhancer effects per MediaPlayer
 * audioSessionId to provide MX Player / VLC-grade 5-band EQ, Bass Boost, and 200% Volume Boost.
 */
class VeloAudioDspController {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var minLevelMb: Short = -1500
    private var maxLevelMb: Short = 1500
    private var bandCount: Int = 5
    private var attachedSessionId: Int = 0

    fun attach(audioSessionId: Int, currentState: AudioDspState): List<String> {
        if (audioSessionId <= 0) return currentState.bandLabels
        if (attachedSessionId == audioSessionId && equalizer != null) {
            applyFullState(currentState)
            return readBandLabels()
        }
        release()
        attachedSessionId = audioSessionId

        try {
            val eq = Equalizer(0, audioSessionId)
            val bands = eq.numberOfBands.toInt().coerceIn(1, 10)
            bandCount = bands
            val range = eq.bandLevelRange
            minLevelMb = range.getOrNull(0) ?: -1500
            maxLevelMb = range.getOrNull(1) ?: 1500
            equalizer = eq
        } catch (_: Exception) {
            equalizer = null
        }

        try {
            bassBoost = BassBoost(0, audioSessionId)
        } catch (_: Exception) {
            bassBoost = null
        }

        try {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId)
        } catch (_: Exception) {
            loudnessEnhancer = null
        }

        applyFullState(currentState)
        return readBandLabels()
    }

    fun applyFullState(state: AudioDspState) {
        setEqEnabled(state.eqEnabled)
        state.bandLevelsNormalized.forEachIndexed { idx, value ->
            if (idx < bandCount) {
                setBandNormalized(idx, value)
            }
        }
        setBassBoostPercent(state.bassBoostPercent)
        setVolumeBoostPercent(state.volumeBoostPercent)
    }

    fun setEqEnabled(enabled: Boolean) {
        try {
            equalizer?.enabled = enabled
        } catch (_: Exception) {
        }
    }

    fun setBandNormalized(bandIndex: Int, normalized: Float) {
        val eq = equalizer ?: return
        if (bandIndex !in 0 until bandCount) return
        val clamped = normalized.coerceIn(-1f, 1f)
        val levelMb = if (clamped >= 0f) {
            (clamped * maxLevelMb).roundToInt()
        } else {
            (-clamped * minLevelMb).roundToInt()
        }.coerceIn(minLevelMb.toInt(), maxLevelMb.toInt()).toShort()
        try {
            eq.setBandLevel(bandIndex.toShort(), levelMb)
        } catch (_: Exception) {
        }
    }

    fun setBassBoostPercent(percent: Int) {
        val bb = bassBoost ?: return
        val clamped = percent.coerceIn(0, 100)
        try {
            bb.enabled = clamped > 0
            if (bb.strengthSupported) {
                bb.setStrength((clamped * 10).toShort())
            }
        } catch (_: Exception) {
        }
    }

    fun setVolumeBoostPercent(percent: Int) {
        val le = loudnessEnhancer ?: return
        val clamped = percent.coerceIn(100, 200)
        val boostPct = clamped - 100
        try {
            if (boostPct <= 0) {
                le.setTargetGain(0)
                le.enabled = false
            } else {
                // Up to +1500 mB (+15 dB) clean loudness boost at 200%
                le.setTargetGain(boostPct * 15)
                le.enabled = true
            }
        } catch (_: Exception) {
        }
    }

    private fun readBandLabels(): List<String> {
        val eq = equalizer ?: return listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
        return try {
            (0 until bandCount.coerceAtMost(5)).map { idx ->
                val hz = eq.getCenterFreq(idx.toShort()) / 1000
                if (hz >= 1000) {
                    val khz = hz / 1000.0
                    if (khz == khz.toInt().toDouble()) "${khz.toInt()}kHz"
                    else "${"%.1f".format(khz)}kHz"
                } else {
                    "${hz}Hz"
                }
            }
        } catch (_: Exception) {
            listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
        }
    }

    fun release() {
        try {
            equalizer?.release()
        } catch (_: Exception) {
        }
        try {
            bassBoost?.release()
        } catch (_: Exception) {
        }
        try {
            loudnessEnhancer?.release()
        } catch (_: Exception) {
        }
        equalizer = null
        bassBoost = null
        loudnessEnhancer = null
        attachedSessionId = 0
    }
}
