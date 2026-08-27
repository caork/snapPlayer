package com.snapplayer.app.ui

import android.net.Uri
import android.util.Log
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.snapplayer.app.SnapPlayerApp
import com.snapplayer.engine.HardwareOnlyException
import com.snapplayer.engine.device.DeviceCapabilityReport
import com.snapplayer.engine.media.MediaContainer
import com.snapplayer.engine.playback.PlaybackSession
import com.snapplayer.engine.playback.PlaybackState
import com.snapplayer.engine.playback.PlaybackUpdate
import com.snapplayer.engine.video.VideoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlayerUiState(
    val container: MediaContainer? = null,
    val capability: DeviceCapabilityReport? = null,
    val state: PlaybackState = PlaybackState.Idle,
    val positionUs: Long = 0L,
    val durationUs: Long = 0L,
    val error: String? = null,
) {
    val isPlaying: Boolean get() = state is PlaybackState.Playing
    val isLoading: Boolean get() = state is PlaybackState.Preparing
}

class PlaybackViewModel(
    private val engine: VideoEngine,
    capability: DeviceCapabilityReport?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PlayerUiState(capability = capability),
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var session: PlaybackSession? = null
    private var pendingContainer: MediaContainer? = null
    private var attachedSurface: Surface? = null
    private var sessionToken = 0

    companion object {
        fun factory(app: SnapPlayerApp): PlaybackViewModel =
            PlaybackViewModel(app.engine, app.capabilityProbe.probe())
    }

    override fun onCleared() {
        releaseSession()
        super.onCleared()
    }

    /** Inspect a URI (hardware-capability check happens at play time). */
    fun open(uri: Uri) {
        sessionToken++
        releaseSession()
        pendingContainer = null
        _uiState.value = _uiState.value.copy(error = null)
        viewModelScope.launch {
            val token = sessionToken
            try {
                val container = withContext(Dispatchers.IO) { engine.inspect(uri) }
                if (token != sessionToken) return@launch
                pendingContainer = container
                _uiState.value = _uiState.value.copy(container = container, durationUs = container.durationUs)
                attachedSurface?.let { startSession(container, it) }
            } catch (t: HardwareOnlyException) {
                if (token == sessionToken) _uiState.value = _uiState.value.copy(error = t.message ?: "cannot play this file")
            } catch (t: Throwable) {
                if (token == sessionToken) _uiState.value = _uiState.value.copy(error = t.message ?: "cannot read this file")
            }
        }
    }

    /** Called by the surface host when a display Surface becomes available. */
    fun attachSurface(surface: Surface) {
        attachedSurface = surface
        Log.i("SnapPlayer", "surface attached; pendingContainer=${pendingContainer != null}")
        pendingContainer?.let { startSession(it, surface) }
    }

    fun detachSurface() {
        attachedSurface = null
        releaseSession()
    }

    /** Drop the current media and return to the picker / capability screen. */
    fun close() {
        sessionToken++
        releaseSession()
        attachedSurface = null
        pendingContainer = null
        _uiState.value = _uiState.value.copy(
            container = null,
            state = PlaybackState.Idle,
            positionUs = 0L,
            durationUs = 0L,
            error = null,
        )
    }

    private fun startSession(container: MediaContainer, surface: Surface) {
        releaseSession()
        Log.i("SnapPlayer", "startSession: ${container.videoMime} ${container.codedWidth}x${container.codedHeight}")
        try {
            val s = engine.play(
                uri = container.uri,
                displaySurface = surface,
                listener = ::onPlaybackUpdate,
            )
            session = s
            _uiState.value = _uiState.value.copy(error = null)
        } catch (t: Throwable) {
            _uiState.value = _uiState.value.copy(error = t.message ?: "cannot start playback")
        }
    }

    private fun onPlaybackUpdate(update: PlaybackUpdate) {
        _uiState.value = _uiState.value.copy(
            state = update.state,
            positionUs = update.positionUs,
            durationUs = update.durationUs,
        )
    }

    fun togglePlay() {
        val s = session ?: return
        if (_uiState.value.isPlaying) s.pause() else s.play()
    }

    fun seekTo(positionUs: Long) {
        session?.seekTo(positionUs)
    }

    private fun releaseSession() {
        session?.release()
        session = null
    }
}