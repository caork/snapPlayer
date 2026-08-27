package com.snapplayer.engine.playback

import android.os.SystemClock

/**
 * Playback master clock.
 *
 * Two sources:
 * - **Audio master**: when an audio track is playing, the [AudioSink] playback
 *   head is the most stable realtime reference on Android. Position =
 *   seekOffset + frames / sampleRate.
 * - **Wall anchor**: audio-less playback uses a [SystemClock.elapsedRealtime]
 *   anchor, rebased on play / seek.
 */
class PlaybackClock {

    private var paused = true

    // Audio master source (provider returns frames played, -1 when unavailable).
    @Volatile
    private var audioFramesProvider: () -> Long = { -1L }
    @Volatile
    private var audioSampleRate = 0
    private var audioOffsetUs = 0L

    // Wall anchor state.
    private var wallAnchorPositionUs = 0L
    private var wallAnchorNanos = 0L

    val isPaused: Boolean get() = paused

    val hasAudioMaster: Boolean get() = audioSampleRate > 0

    /** Switch to audio-master timekeeping once the sink exists. */
    fun setAudioMaster(provider: () -> Long, sampleRate: Int) {
        audioFramesProvider = provider
        audioSampleRate = sampleRate
        audioOffsetUs = wallAnchorPositionUs
    }

    fun play() {
        if (!paused) return
        paused = false
        if (!hasAudioMaster) {
            wallAnchorNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    fun pause() {
        if (paused) return
        paused = true
        if (!hasAudioMaster) {
            wallAnchorPositionUs = positionUs()
        }
    }

    /** Rebase timekeeping after a seek. */
    fun seekTo(positionUs: Long) {
        audioOffsetUs = positionUs
        wallAnchorPositionUs = positionUs
        wallAnchorNanos = SystemClock.elapsedRealtimeNanos()
    }

    fun positionUs(): Long {
        if (hasAudioMaster) {
            val frames = audioFramesProvider()
            if (frames >= 0) {
                return audioOffsetUs + frames * 1_000_000L / audioSampleRate
            }
        }
        if (paused) return wallAnchorPositionUs
        val now = SystemClock.elapsedRealtimeNanos()
        return wallAnchorPositionUs + (now - wallAnchorNanos) / 1000L
    }
}