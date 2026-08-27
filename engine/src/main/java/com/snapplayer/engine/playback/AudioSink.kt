package com.snapplayer.engine.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaFormat
import com.snapplayer.engine.ScLog
import java.nio.ByteBuffer

/**
 * Owns the [AudioTrack] for a decoded audio track.
 *
 * Uses MODE_STREAM with blocking writes: AudioTrack.write blocks when its
 * buffer is full, which paces decode to realtime for free. The playback head
 * doubles as the master clock for A/V sync.
 */
class AudioSink {

    private var track: AudioTrack? = null

    val sampleRate: Int get() = track?.sampleRate ?: 0

    fun create(format: MediaFormat) {
        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        val channelMask = channelMaskFor(channelCount)
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
        val bufferSize = (minBuffer * 4).coerceAtLeast(64 * 1024)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        val audioFormat = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(channelMask)
            .setEncoding(encoding)
            .build()

        val t = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(audioFormat)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        check(t.state == AudioTrack.STATE_INITIALIZED) {
            "AudioTrack failed to initialize (sampleRate=$sampleRate ch=$channelCount enc=$encoding)"
        }
        track?.release()
        track = t
        ScLog.i("AudioSink created: ${sampleRate}Hz ch=$channelCount enc=$encoding buf=$bufferSize")
    }

    /** Blocking write of a decoded PCM chunk. Returns bytes written. */
    fun write(buffer: ByteBuffer, size: Int): Int {
        val t = track ?: return 0
        val written = t.write(buffer, size, AudioTrack.WRITE_BLOCKING)
        if (written < 0) {
            ScLog.w("AudioTrack.write returned $written")
        }
        return written
    }

    fun play() {
        track?.play()
    }

    fun pause() {
        track?.pause()
    }

    fun flush() {
        track?.flush()
    }

    /** Playback head in frames; -1 if the sink is not initialized. */
    fun playbackHeadFrames(): Long {
        val t = track ?: return -1L
        return try {
            t.playbackHeadPosition.toLong()
        } catch (_: Exception) {
            -1L
        }
    }

    fun release() {
        track?.release()
        track = null
    }

    companion object {
        fun channelMaskFor(channelCount: Int): Int = when (channelCount) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            2 -> AudioFormat.CHANNEL_OUT_STEREO
            6 -> AudioFormat.CHANNEL_OUT_5POINT1
            8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            4 -> AudioFormat.CHANNEL_OUT_QUAD
            else -> if (channelCount > 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        }
    }
}