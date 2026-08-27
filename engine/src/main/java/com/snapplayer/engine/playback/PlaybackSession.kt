package com.snapplayer.engine.playback

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.snapplayer.engine.HardwareOnlyException
import com.snapplayer.engine.ScLog
import com.snapplayer.engine.codec.CodecCandidate
import com.snapplayer.engine.codec.HardwareCodecSelector
import com.snapplayer.engine.gpu.EglCore
import com.snapplayer.engine.gpu.TextureRenderer
import com.snapplayer.engine.gpu.WindowSurface
import com.snapplayer.engine.media.MediaContainer
import com.snapplayer.engine.media.VideoGeometry
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * One playback session for a single [MediaContainer].
 *
 * Hardware-only path:
 *
 * ```text
 * MediaExtractor
 *   → Qualcomm HW video decoder (Surface output)
 *   → SurfaceTexture
 *   → Adreno GLES (TextureRenderer)
 *   → display Surface
 * ```
 *
 * Audio (when present): hardware audio decoder → PCM → [AudioSink].
 * The audio sink's playback head is the master clock; without audio the
 * session uses a wall-clock anchor.
 *
 * Threading: a single worker thread owns the extractors, codecs, the EGL
 * context, and the render loop (EGL is thread-affine). Commands
 * (play/pause/seek/release) are enqueued from any thread and executed on the
 * worker.
 */
class PlaybackSession internal constructor(
    private val context: Context,
    private val container: MediaContainer,
    private val selector: HardwareCodecSelector,
    private val displaySurface: Surface,
    private val listener: PlaybackListener?,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private val running = AtomicBoolean(true)
    private val wake = Object()

    // Commands (written from any thread, read on the worker).
    @Volatile private var playRequested = false
    @Volatile private var pauseRequested = false
    @Volatile private var seekRequestedUs = -1L
    @Volatile private var releaseRequested = false

    // Observable state.
    private var currentState: PlaybackState = PlaybackState.Idle
    private var currentPositionUs = 0L
    private var lastEmitMs = 0L

    private var thread: Thread? = null

    fun start() {
        thread = thread(name = "snap-player", isDaemon = true) {
            try {
                runSession(displaySurface)
            } catch (t: Throwable) {
                ScLog.e("playback session failed", t)
                emit(PlaybackState.Error(t.message ?: t.javaClass.simpleName))
            } finally {
                running.set(false)
            }
        }
    }

    fun play() {
        playRequested = true
        wake()
    }

    fun pause() {
        pauseRequested = true
        wake()
    }

    fun seekTo(positionUs: Long) {
        seekRequestedUs = positionUs.coerceAtLeast(0L)
        wake()
    }

    fun release() {
        releaseRequested = true
        wake()
        thread?.join(2000)
        thread = null
    }

    private fun wake() {
        synchronized(wake) {
            wake.notifyAll()
        }
    }

    private fun runSession(displaySurface: Surface) {
        var egl: EglCore? = null
        var window: WindowSurface? = null
        var renderer: TextureRenderer? = null
        var surfaceTexture: SurfaceTexture? = null
        var decoderSurface: Surface? = null
        var videoCodec: MediaCodec? = null
        var audioCodec: MediaCodec? = null
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        val audioSink = AudioSink()
        val clock = PlaybackClock()
        val frameAvailable = AtomicBoolean(false)

        emit(PlaybackState.Preparing)

        try {
            // ---- GL setup; this thread becomes the EGL thread ----
            egl = EglCore()
            window = WindowSurface(egl, displaySurface, releaseSurface = false)
            window.makeCurrent()
            renderer = TextureRenderer()
            renderer.create()
            surfaceTexture = SurfaceTexture(renderer.oesTextureId)
            surfaceTexture.setDefaultBufferSize(
                container.codedWidth.coerceAtLeast(1),
                container.codedHeight.coerceAtLeast(1),
            )
            surfaceTexture.setOnFrameAvailableListener {
                frameAvailable.set(true)
            }
            decoderSurface = Surface(surfaceTexture)

            // ---- video: hardware decoder into the SurfaceTexture ----
            // Open the per-track extractor first so the codec is configured with
            // the track's real MediaFormat, which carries the codec-specific data
            // (CSD: SPS/PPS for AVC, VPS/SPS/PPS for HEVC, …). Configuring from a
            // hand-built format with only mime/width/height omits CSD, so the
            // decoder cannot parse any frame and emits only EOS → black screen.
            videoExtractor = extractorFor(container.uri, container.videoTrackIndex)
            val videoTrackFormat = videoExtractor.getTrackFormat(container.videoTrackIndex)
            val videoCandidate = selector.selectVideoDecoder(
                mime = container.videoMime,
                width = container.codedWidth,
                height = container.codedHeight,
            )
            videoCodec = createConfiguredVideoDecoder(
                candidate = videoCandidate,
                trackFormat = videoTrackFormat,
                surface = decoderSurface,
            )
            videoCodec.start()

            // ---- audio: hardware decoder → PCM → AudioSink ----
            var audioCandidate: CodecCandidate? = null
            var audioFormat: MediaFormat? = null
            if (container.hasAudio && container.audioMime != null) {
                try {
                    audioCandidate = selector.selectAudioDecoder(container.audioMime)
                    val audioProbe = MediaExtractor()
                    try {
                        audioProbe.setDataSource(context, container.uri, null)
                        audioProbe.selectTrack(container.audioTrackIndex ?: 0)
                        audioFormat = audioProbe.getTrackFormat(container.audioTrackIndex ?: 0)
                    } finally {
                        audioProbe.release()
                    }
                    audioCodec = selector.createByName(audioCandidate)
                    audioCodec.configure(audioFormat, null, null, 0)
                    audioCodec.start()
                } catch (t: HardwareOnlyException) {
                    ScLog.w("audio decode unavailable, playing without audio: ${t.message}")
                    audioCandidate = null
                }
            }

            // ---- per-track extractors (video extractor opened above for CSD) ----
            audioExtractor = if (audioCandidate != null && container.audioTrackIndex != null) {
                extractorFor(container.uri, container.audioTrackIndex)
            } else {
                null
            }

            ScLog.i(
                "session: video=${videoCandidate.name} audio=${audioCandidate?.name ?: "none"} " +
                    "coded=${container.codedWidth}x${container.codedHeight} " +
                    "display=${container.displayWidth}x${container.displayHeight} " +
                    "rot=${container.rotation} dur=${container.durationUs}us",
            )

            val videoInfo = MediaCodec.BufferInfo()
            val audioInfo = MediaCodec.BufferInfo()
            var videoEosQueued = false
            var audioEosQueued = false
            var videoEosDrained = false
            var audioEosDrained = false
            var heldVideoIndex = -1
            var heldVideoPts = 0L
            var lastPresentedPtsUs = 0L
            var framesRendered = 0
            var clockConfigured = false
            val renderEarlyUs = 40_000L

            emit(PlaybackState.Paused)

            while (running.get()) {
                if (releaseRequested) break

                // ---- commands ----
                if (seekRequestedUs >= 0) {
                    val target = seekRequestedUs
                    seekRequestedUs = -1
                    ScLog.i("seek ${target}us")
                    videoCodec.flush()
                    audioCodec?.flush()
                    videoExtractor.seekTo(target, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    audioExtractor?.seekTo(target, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    videoEosQueued = false
                    audioEosQueued = false
                    videoEosDrained = false
                    audioEosDrained = false
                    heldVideoIndex = -1
                    audioSink.flush()
                    clock.seekTo(target)
                    currentPositionUs = target
                    emit(currentState, target)
                }

                if (playRequested) {
                    playRequested = false
                    if (clock.isPaused) {
                        clock.play()
                        audioSink.play()
                        emit(PlaybackState.Playing, currentPositionUs)
                    }
                }
                if (pauseRequested) {
                    pauseRequested = false
                    if (!clock.isPaused) {
                        clock.pause()
                        audioSink.pause()
                        emit(PlaybackState.Paused, currentPositionUs)
                    }
                }

                if (!clock.isPaused) {
                    // ---- feed ----
                    feedSample(
                        extractor = videoExtractor,
                        codec = videoCodec,
                        eosQueued = videoEosQueued,
                    ) { videoEosQueued = true }

                    val ae = audioExtractor
                    val ac = audioCodec
                    if (ae != null && ac != null) {
                        feedSample(
                            extractor = ae,
                            codec = ac,
                            eosQueued = audioEosQueued,
                        ) { audioEosQueued = true }

                        // ---- drain audio → sink ----
                        var audioChangedFormat = false
                        drainAudio(
                            codec = ac,
                            sink = audioSink,
                            formatChanged = { audioChangedFormat = true },
                            eosDrained = audioEosDrained,
                        ) { audioEosDrained = true }
                        if (audioChangedFormat && !clockConfigured) {
                            clock.setAudioMaster(
                                provider = { audioSink.playbackHeadFrames() },
                                sampleRate = audioSink.sampleRate,
                            )
                            clockConfigured = true
                            if (!clock.isPaused) {
                                clock.play()
                                audioSink.play()
                            }
                        }
                    } else {
                        audioEosDrained = true
                    }

                    // ---- drain video, paced by clock ----
                    if (heldVideoIndex >= 0) {
                        if (clock.positionUs() >= heldVideoPts - renderEarlyUs) {
                            videoCodec.releaseOutputBuffer(heldVideoIndex, true)
                            lastPresentedPtsUs = heldVideoPts
                            heldVideoIndex = -1
                        }
                    } else {
                        val idx = videoCodec.dequeueOutputBuffer(videoInfo, 0)
                        when {
                            idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                            idx >= 0 -> {
                                if (videoInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                    videoCodec.releaseOutputBuffer(idx, false)
                                    videoEosDrained = true
                                } else if (clock.positionUs() >= videoInfo.presentationTimeUs - renderEarlyUs) {
                                    videoCodec.releaseOutputBuffer(idx, true)
                                    lastPresentedPtsUs = videoInfo.presentationTimeUs
                                } else {
                                    heldVideoIndex = idx
                                    heldVideoPts = videoInfo.presentationTimeUs
                                }
                            }
                        }
                    }

                    // ---- render latest frame ----
                    if (frameAvailable.compareAndSet(true, false)) {
                        surfaceTexture.updateTexImage()
                        val (sx, sy) = VideoGeometry.fitScale(
                            videoAspect = VideoGeometry.displayAspect(
                                container.codedWidth,
                                container.codedHeight,
                                container.rotation,
                            ),
                            windowWidth = window.width,
                            windowHeight = window.height,
                        )
                        renderer.draw(
                            surfaceTexture = surfaceTexture,
                            // Decoder Surface output already bakes container
                            // rotation into the transform matrix.
                            extraRotationDegrees = 0,
                            fitScaleX = sx,
                            fitScaleY = sy,
                        )
                        // Present at the frame's PTS so the compositor keeps
                        // smooth cadence; fall back to now for safety.
                        window.setPresentationTime(
                            if (lastPresentedPtsUs > 0L) {
                                lastPresentedPtsUs * 1000L
                            } else {
                                SystemClock.elapsedRealtimeNanos()
                            },
                        )
                        val swapped = window.swapBuffers()
                        framesRendered++
                        if (framesRendered == 1) {
                            ScLog.i(
                                "first frame rendered into ${window.width}x${window.height} " +
                                    "swap=$swapped",
                            )
                        } else if (framesRendered % 300 == 0) {
                            ScLog.i("rendered $framesRendered frames (swap=$swapped)")
                        }
                    }

                    // ---- EOS bookkeeping ----
                    val videoDone = videoEosQueued && videoEosDrained
                    // Without an audio track (no container audio, or no
                    // hardware audio decoder), the video alone ends the file.
                    val audioTrackAbsent = ac == null || audioCandidate == null
                    val audioDone = if (audioTrackAbsent) true else audioEosQueued && audioEosDrained
                    if (videoDone && audioDone) {
                        emit(PlaybackState.Ended, currentPositionUs)
                        break
                    }
                }

                emitPositionThrottled(clock)
                waitForWork()
            }
        } catch (t: HardwareOnlyException) {
            ScLog.e(t.message.orEmpty(), t)
            emit(PlaybackState.Error(t.message ?: "hardware decode unavailable"))
        } catch (t: Throwable) {
            ScLog.e("session error: ${t.message}", t)
            emit(PlaybackState.Error(t.message ?: t.javaClass.simpleName))
        } finally {
            audioSink.release()
            runCatching { videoCodec?.stop() }
            runCatching { videoCodec?.release() }
            runCatching { audioCodec?.stop() }
            runCatching { audioCodec?.release() }
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
            runCatching { decoderSurface?.release() }
            runCatching { surfaceTexture?.release() }
            runCatching { renderer?.release() }
            runCatching { window?.release() }
            runCatching { egl?.release() }
            running.set(false)
        }
    }

    private fun createConfiguredVideoDecoder(
        candidate: CodecCandidate,
        trackFormat: MediaFormat,
        surface: Surface,
    ): MediaCodec {
        val codec = selector.createByName(candidate)
        // Configure with the extractor's track format so codec-specific data
        // (CSD-0/CSD-1) is delivered to the decoder before the first sample.
        codec.configure(trackFormat, surface, null, 0)
        return codec
    }

    private fun extractorFor(uri: Uri, trackIndex: Int): MediaExtractor {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        extractor.selectTrack(trackIndex)
        return extractor
    }

    /** Push one sample; queue EOS when the extractor is exhausted. */
    private fun feedSample(
        extractor: MediaExtractor,
        codec: MediaCodec,
        eosQueued: Boolean,
        markEosQueued: () -> Unit,
    ) {
        if (eosQueued) return
        val idx = codec.dequeueInputBuffer(0)
        if (idx < 0) return
        val buffer = codec.getInputBuffer(idx) ?: return
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) {
            codec.queueInputBuffer(idx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            markEosQueued()
            return
        }
        codec.queueInputBuffer(idx, 0, size, extractor.sampleTime, 0)
        extractor.advance()
    }

    /** Drain decoded PCM into the [AudioSink]; create the sink on format change. */
    private fun drainAudio(
        codec: MediaCodec,
        sink: AudioSink,
        formatChanged: () -> Unit,
        eosDrained: Boolean,
        markEosDrained: () -> Unit,
    ) {
        if (eosDrained) return
        val info = MediaCodec.BufferInfo()
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, 0)
            when {
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val format = codec.outputFormat
                    if (sink.sampleRate == 0) {
                        sink.create(format)
                        // The sink must be playing before any blocking write,
                        // otherwise WRITE_BLOCKING fills the buffer and stalls
                        // the whole worker loop. Play it immediately; the
                        // session clock gates the actual drain below.
                        sink.play()
                        formatChanged()
                    }
                }
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                idx >= 0 -> {
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        codec.releaseOutputBuffer(idx, false)
                        markEosDrained()
                        break
                    }
                    val buffer = codec.getOutputBuffer(idx) ?: run {
                        codec.releaseOutputBuffer(idx, false)
                        break
                    }
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    var written = 0
                    while (written < info.size) {
                        val n = sink.write(buffer, info.size - written)
                        if (n <= 0) break
                        written += n
                    }
                    codec.releaseOutputBuffer(idx, false)
                }
            }
        }
    }

    private fun emitPositionThrottled(clock: PlaybackClock) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastEmitMs < 250 && currentState is PlaybackState.Playing) return
        lastEmitMs = now
        val pos = clock.positionUs().coerceIn(0L, container.durationUs.coerceAtLeast(0L))
        currentPositionUs = pos
        if (currentState is PlaybackState.Playing) {
            emit(PlaybackState.Playing, pos)
        }
    }

    private fun waitForWork() {
        synchronized(wake) {
            wake.wait(10)
        }
    }

    private fun emit(state: PlaybackState, positionUs: Long = currentPositionUs) {
        currentState = state
        currentPositionUs = positionUs
        val update = PlaybackUpdate(
            state = state,
            positionUs = positionUs,
            durationUs = container.durationUs,
        )
        mainHandler.post { listener?.onUpdate(update) }
    }
}