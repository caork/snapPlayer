package com.snapplayer.engine.playback

sealed interface PlaybackState {
    data object Idle : PlaybackState
    data object Preparing : PlaybackState
    data object Playing : PlaybackState
    data object Paused : PlaybackState
    data object Ended : PlaybackState
    data class Error(val message: String) : PlaybackState
}

data class PlaybackUpdate(
    val state: PlaybackState,
    val positionUs: Long = 0L,
    val durationUs: Long = 0L,
)

fun interface PlaybackListener {
    fun onUpdate(update: PlaybackUpdate)
}