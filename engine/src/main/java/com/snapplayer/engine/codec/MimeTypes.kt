package com.snapplayer.engine.codec

object MimeTypes {
    const val AVC = "video/avc"
    const val HEVC = "video/hevc"
    const val AV1 = "video/av01"
    const val VP9 = "video/x-vnd.on2.vp9"
    const val MPEG4 = "video/mp4v-es"
    const val AAC = "audio/mp4a-latm"
    const val MP3 = "audio/mpeg"
    const val OPUS = "audio/opus"
    const val FLAC = "audio/flac"
    const val VORBIS = "audio/vorbis"

    val VIDEO_MIMES = listOf(AVC, HEVC, AV1, VP9, MPEG4)
    val AUDIO_MIMES = listOf(AAC, MP3, OPUS, FLAC, VORBIS)
}