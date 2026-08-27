package com.snapplayer.engine.video

import android.content.Context
import android.net.Uri
import android.view.Surface
import com.snapplayer.engine.codec.HardwareCodecSelector
import com.snapplayer.engine.media.MediaContainer
import com.snapplayer.engine.media.MediaContainerInspector
import com.snapplayer.engine.playback.PlaybackListener
import com.snapplayer.engine.playback.PlaybackSession

/**
 * Facade for the hardware playback engine.
 *
 * ```text
 * engine.inspect(uri)      → MediaContainer          (what is this file?)
 * engine.play(uri, surface) → PlaybackSession        (hardware decode + GL render)
 * ```
 *
 * The caller owns the display [Surface] lifecycle; the session renders into it
 * and must be released before the surface is destroyed.
 */
class VideoEngine(
    context: Context,
    private val selector: HardwareCodecSelector = HardwareCodecSelector(),
) {
    private val inspector = MediaContainerInspector(context)

    fun inspect(uri: Uri): MediaContainer = inspector.inspect(uri)

    /**
     * Open a playback session for [uri] rendering into [displaySurface].
     * The returned session must be [PlaybackSession.release]d.
     */
    fun play(
        uri: Uri,
        displaySurface: Surface,
        listener: PlaybackListener? = null,
    ): PlaybackSession {
        val container = inspect(uri)
        val session = PlaybackSession(
            context = inspector.context,
            container = container,
            selector = selector,
            displaySurface = displaySurface,
            listener = listener,
        )
        session.start()
        // Auto-play on open: without this the session sits in Paused and the
        // decode/render loop (gated on !clock.isPaused) never runs, so opening
        // a video via SAF or an incoming ACTION_VIEW intent shows a black screen.
        session.play()
        return session
    }
}