package com.snapplayer.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.snapplayer.app.ui.PlaybackViewModel
import com.snapplayer.app.ui.screens.HomeScreen
import com.snapplayer.app.ui.theme.SnapPlayerTheme

class MainActivity : ComponentActivity() {
    private val viewModel: PlaybackViewModel by viewModels {
        viewModelFactory {
            initializer {
                PlaybackViewModel.factory(app())
            }
        }
    }

    private fun app(): SnapPlayerApp = application as SnapPlayerApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SnapPlayerTheme {
                HomeScreen(viewModel)
            }
        }
        handleIncoming(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    private fun handleIncoming(intent: Intent) {
        val uri = incomingUri(intent) ?: return
        val mime = intent.type ?: contentResolver.getType(uri).orEmpty()
        if (mime.startsWith("video/") || likelyVideo(uri)) {
            viewModel.open(uri)
        }
    }

    private fun likelyVideo(uri: Uri): Boolean {
        val name = uri.lastPathSegment.orEmpty().lowercase()
        return name.endsWith(".mp4") || name.endsWith(".mkv") || name.endsWith(".mov") ||
            name.endsWith(".webm") || name.endsWith(".3gp") || name.endsWith(".ts") ||
            name.endsWith(".avi")
    }

    private fun incomingUri(intent: Intent): Uri? {
        return when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> extraStream(intent)
            else -> intent.data
        }
    }

    private fun extraStream(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }
}