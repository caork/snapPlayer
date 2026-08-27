package com.snapplayer.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snapplayer.app.ui.PlaybackViewModel
import com.snapplayer.app.ui.components.VideoSurfaceHost
import com.snapplayer.engine.playback.PlaybackState
import java.util.Locale

@Composable
fun PlayerScreen(
    viewModel: PlaybackViewModel,
    onClose: () -> Unit,
) {
    val ui by viewModel.uiState.collectAsState()

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        VideoSurfaceHost(
            modifier = Modifier.fillMaxSize(),
            onSurfaceReady = { viewModel.attachSurface(it) },
            onSurfaceDestroyed = { viewModel.detachSurface() },
        )

        val error = ui.error
        if (error != null) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                fontSize = 14.sp,
            )
        }

        PlayerControls(
            isPlaying = ui.isPlaying,
            isLoading = ui.isLoading,
            positionUs = ui.positionUs,
            durationUs = ui.durationUs,
            onTogglePlay = { viewModel.togglePlay() },
            onSeek = { viewModel.seekTo(it) },
            onClose = onClose,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun PlayerControls(
    isPlaying: Boolean,
    isLoading: Boolean,
    positionUs: Long,
    durationUs: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderHeld by remember { mutableStateOf(false) }
    var heldProgress by remember { mutableStateOf(0f) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color(0xCC071018),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = formatTime(positionUs),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 4.dp),
                )
                Slider(
                    value = if (sliderHeld) heldProgress else positionToProgress(positionUs, durationUs),
                    onValueChange = {
                        sliderHeld = true
                        heldProgress = it
                    },
                    onValueChangeFinished = {
                        val target = progressToPosition(heldProgress, durationUs)
                        sliderHeld = false
                        onSeek(target)
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(
                    text = formatTime(durationUs),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 12.sp,
                )
                IconButton(onClick = onClose) {
                    Text(
                        text = "✕",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 16.sp,
                    )
                }
            }
        }
    }
}

private fun positionToProgress(positionUs: Long, durationUs: Long): Float {
    if (durationUs <= 0) return 0f
    return (positionUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
}

private fun progressToPosition(progress: Float, durationUs: Long): Long =
    (progress * durationUs).toLong().coerceAtLeast(0L)

private fun formatTime(us: Long): String {
    val totalSeconds = us / 1_000_000L
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}