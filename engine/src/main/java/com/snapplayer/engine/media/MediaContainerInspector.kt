package com.snapplayer.engine.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.snapplayer.engine.NoVideoTrackException
import com.snapplayer.engine.ScLog

/**
 * Passive description of a playable media container. No codecs are created
 * here; this is only what a [MediaExtractor] walk reveals.
 */
data class MediaContainer(
    val uri: Uri,
    val displayName: String,
    val videoTrackIndex: Int,
    val audioTrackIndex: Int?,
    val videoMime: String,
    val audioMime: String?,
    val codedWidth: Int,
    val codedHeight: Int,
    val rotation: Int,
    val displayWidth: Int,
    val displayHeight: Int,
    val durationUs: Long,
    val frameRate: Float,
    val videoBitrateBps: Int,
    val sampleRate: Int? = null,
    val channelCount: Int? = null,
) {
    val hasAudio: Boolean get() = audioTrackIndex != null && audioMime != null
}

class MediaContainerInspector(context: Context) {

    val context: Context = context.applicationContext

    fun inspect(uri: Uri): MediaContainer {
        val extractor = MediaExtractor()
        val retriever = MediaMetadataRetriever()
        try {
            extractor.setDataSource(context, uri, null)
            retriever.setDataSource(context, uri)

            var videoTrack = -1
            var audioTrack = -1
            var videoMime = "video/avc"
            var audioMime: String? = null
            var width = 0
            var height = 0
            var rotation = 0
            var durationUs = 0L
            var frameRate = 30f
            var videoBitrate = 0
            var sampleRate: Int? = null
            var channelCount: Int? = null

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoTrack < 0) {
                    videoTrack = i
                    videoMime = mime
                    width = format.getInteger(MediaFormat.KEY_WIDTH)
                    height = format.getInteger(MediaFormat.KEY_HEIGHT)
                    rotation = formatInt(format, MediaFormat.KEY_ROTATION)
                    if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        frameRate = runCatching {
                            format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                        }.getOrElse { format.getFloat(MediaFormat.KEY_FRAME_RATE) }
                    }
                    if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        videoBitrate = format.getInteger(MediaFormat.KEY_BIT_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationUs = format.getLong(MediaFormat.KEY_DURATION)
                    }
                } else if (mime.startsWith("audio/") && audioTrack < 0) {
                    audioTrack = i
                    audioMime = mime
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }

            if (videoTrack < 0) {
                throw NoVideoTrackException()
            }
            if (width == 0 || height == 0) {
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            }
            val retrieverRotation = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0
            val retrieverWidth = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
            )?.toIntOrNull() ?: 0
            val retrieverHeight = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
            )?.toIntOrNull() ?: 0
            rotation = VideoGeometry.detectRotation(
                extractorRotation = rotation,
                retrieverRotation = retrieverRotation,
                codedWidth = width,
                codedHeight = height,
                retrieverWidth = retrieverWidth,
                retrieverHeight = retrieverHeight,
            )
            if (durationUs == 0L) {
                durationUs = (retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull() ?: 0L) * 1000
            }
            val displayWidth = VideoGeometry.displayWidth(width, height, rotation)
            val displayHeight = VideoGeometry.displayHeight(width, height, rotation)
            val name = uri.lastPathSegment.orEmpty()

            ScLog.i(
                "inspect coded=${width}x${height} rot=$rotation display=${displayWidth}x${displayHeight} " +
                    "video=$videoMime audio=$audioMime dur=${durationUs}us",
            )
            return MediaContainer(
                uri = uri,
                displayName = name,
                videoTrackIndex = videoTrack,
                audioTrackIndex = if (audioTrack >= 0) audioTrack else null,
                videoMime = videoMime,
                audioMime = audioMime,
                codedWidth = width,
                codedHeight = height,
                rotation = rotation,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                durationUs = durationUs,
                frameRate = frameRate,
                videoBitrateBps = videoBitrate,
                sampleRate = sampleRate,
                channelCount = channelCount,
            )
        } finally {
            extractor.release()
            retriever.release()
        }
    }

    private fun formatInt(format: MediaFormat, key: String): Int {
        if (!format.containsKey(key)) return 0
        return runCatching { format.getInteger(key) }.getOrDefault(0)
    }
}