package com.example.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

enum class PlaybackOwner {
    NONE,
    FULL_VIDEO,
    FULL_AUDIO,
    FLOATING_PIP,
    WEBVIEW_MEDIA,
    READER_TTS
}

/**
 * Single-source-of-truth audio/video playback arbiter for Velo Browser on Android.
 *
 * Prevents clashes between full-screen Video Player, Music Player, Floating PiP mini-player,
 * WebView HTML5 <video>/<audio> elements, and Reader Mode TextToSpeech:
 * whenever any source claims active playback, every other active source is auto-paused
 * and system AudioFocus is managed cleanly across API levels.
 */
class VeloMediaPlaybackCoordinator(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _activeOwner = MutableStateFlow(PlaybackOwner.NONE)
    val activeOwner: StateFlow<PlaybackOwner> = _activeOwner.asStateFlow()

    private val pauseCallbacks = ConcurrentHashMap<PlaybackOwner, CopyOnWriteArrayList<() -> Unit>>()
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus: Boolean = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                pauseAll(abandonSystemFocus = false)
            }
        }
    }

    fun registerPauseHandler(owner: PlaybackOwner, onPause: () -> Unit): () -> Unit {
        if (owner == PlaybackOwner.NONE) return {}
        val list = pauseCallbacks.getOrPut(owner) { CopyOnWriteArrayList() }
        list.add(onPause)
        return {
            pauseCallbacks[owner]?.remove(onPause)
        }
    }

    /**
     * Claims exclusive in-app playback for [owner], auto-pausing every other registered source.
     */
    fun claimPlayback(owner: PlaybackOwner, isSpeech: Boolean = false, isAudioOnly: Boolean = false) {
        if (owner == PlaybackOwner.NONE) return
        val previous = _activeOwner.value
        _activeOwner.value = owner

        // Auto-pause all competing playback sources on Main thread
        pauseCompetingOwners(exclude = owner)

        if (!hasAudioFocus || previous != owner) {
            requestSystemAudioFocus(isSpeech = isSpeech, isAudioOnly = isAudioOnly)
        }
    }

    fun pauseCompetingOwners(exclude: PlaybackOwner) {
        pauseCallbacks.forEach { (owner, callbacks) ->
            if (owner != exclude && callbacks.isNotEmpty()) {
                val snapshot = callbacks.toList()
                runOnMain {
                    snapshot.forEach { cb ->
                        try {
                            cb()
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
    }

    fun releasePlayback(owner: PlaybackOwner) {
        if (_activeOwner.value == owner) {
            _activeOwner.value = PlaybackOwner.NONE
            abandonSystemAudioFocus()
        }
    }

    fun pauseAll(abandonSystemFocus: Boolean = true) {
        _activeOwner.value = PlaybackOwner.NONE
        pauseCallbacks.values.forEach { callbacks ->
            val snapshot = callbacks.toList()
            runOnMain {
                snapshot.forEach { cb ->
                    try {
                        cb()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        if (abandonSystemFocus) {
            abandonSystemAudioFocus()
        }
    }

    private fun requestSystemAudioFocus(isSpeech: Boolean, isAudioOnly: Boolean) {
        val am = audioManager ?: return
        val contentType = when {
            isSpeech -> AudioAttributes.CONTENT_TYPE_SPEECH
            isAudioOnly -> AudioAttributes.CONTENT_TYPE_MUSIC
            else -> AudioAttributes.CONTENT_TYPE_MOVIE
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(contentType)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                    .setWillPauseWhenDucked(false)
                    .build()
                focusRequest = req
                val res = am.requestAudioFocus(req)
                hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                val res = am.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
                hasAudioFocus = res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (_: Throwable) {
            hasAudioFocus = false
        }
    }

    private fun abandonSystemAudioFocus() {
        val am = audioManager ?: return
        if (!hasAudioFocus && focusRequest == null) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(focusChangeListener)
            }
        } catch (_: Throwable) {
        } finally {
            hasAudioFocus = false
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
