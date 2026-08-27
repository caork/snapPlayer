package com.snapplayer.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.snapplayer.app.ui.PlaybackViewModel
import com.snapplayer.engine.device.DeviceCapabilityReport

@Composable
fun HomeScreen(viewModel: PlaybackViewModel) {
    val ui by viewModel.uiState.collectAsState()

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.open(uri)
        }
    }

    // Player visibility is derived from the ViewModel state, not local UI
    // state, so that BOTH the SAF picker and an external ACTION_VIEW /
    // ACTION_SEND intent (which call viewModel.open() directly from
    // MainActivity) switch to the player surface. With a local flag, an
    // external intent set the container but never composed PlayerScreen, so
    // the SurfaceView never attached and playback never started (black screen).
    if (ui.container != null) {
        PlayerScreen(
            viewModel = viewModel,
            onClose = { viewModel.close() },
        )
    } else {
        CapabilityScreen(
            capability = ui.capability,
            onPick = {
                launcher.launch(arrayOf("video/*"))
            },
        )
    }
}

@Composable
private fun CapabilityScreen(
    capability: DeviceCapabilityReport?,
    onPick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text(
            text = "SnapPlayer",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "Hardware-only Android video player. Decode on the video codec block, render on Adreno.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = onPick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Text("Open video", modifier = Modifier.padding(start = 8.dp))
        }

        Spacer(Modifier.height(24.dp))

        if (capability != null) {
            CapabilityCard(capability)
        }
    }
}

@Composable
private fun CapabilityCard(capability: DeviceCapabilityReport) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
            Text(
                text = "Device capability (live MediaCodecList)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))

            Text(
                text = capability.summaryLine,
                style = MaterialTheme.typography.bodyMedium,
                color = if (capability.v1Supported) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CapabilityDot(
                    label = "HEVC",
                    ok = capability.hardwareHevcDecoder,
                )
                CapabilityDot(
                    label = "AVC",
                    ok = capability.hardwareAvcDecoder,
                )
                CapabilityDot(
                    label = "AV1",
                    ok = capability.hardwareAv1Decoder,
                )
                CapabilityDot(
                    label = "VP9",
                    ok = capability.hardwareAvp9Decoder,
                )
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = "${capability.device} · ${capability.socModel.ifBlank { capability.hardware }}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "API ${capability.sdkInt} · ${capability.videoDecoders.size} video decoders",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (capability.notes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                capability.notes.forEach { note ->
                    Text(
                        text = "• $note",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun CapabilityDot(label: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (ok) "●" else "○",
            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Text(
            text = " $label",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}