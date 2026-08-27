package com.snapplayer.engine.codec

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities

/**
 * A decode-focused [android.media.MediaCodecInfo] snapshot.
 *
 * Kept deliberately lean: for playback the decisions that matter are "is it
 * hardware", "which vendor", and "can it decode this frame size".
 */
data class CodecCandidate(
    val name: String,
    val mime: String,
    val hardwareAccelerated: Boolean,
    val softwareOnly: Boolean,
    val vendor: Boolean,
    val vendorFamily: VendorFamily,
    val maxWidth: Int,
    val maxHeight: Int,
    val profileLevels: List<Pair<Int, Int>> = emptyList(),
    val vendorParameters: List<String> = emptyList(),
) {
    val isQualcomm: Boolean get() = vendorFamily == VendorFamily.QUALCOMM
    val supportsHardwareDecode: Boolean
        get() = hardwareAccelerated && !softwareOnly && !CodecName.isGoogleAosp(name)

    fun supportsSize(width: Int, height: Int): Boolean {
        if (maxWidth <= 0 || maxHeight <= 0) return true
        val w = maxOf(width, height)
        val h = minOf(width, height)
        val maxW = maxOf(maxWidth, maxHeight)
        val maxH = minOf(maxWidth, maxHeight)
        return w <= maxW && h <= maxH
    }

    companion object {
        fun from(info: MediaCodecInfo, mime: String): CodecCandidate {
            val caps: CodecCapabilities? = runCatching { info.getCapabilitiesForType(mime) }.getOrNull()
            val video = caps?.videoCapabilities
            val profileLevels = caps?.profileLevels?.map { it.profile to it.level }.orEmpty()
            return CodecCandidate(
                name = info.name,
                mime = mime,
                hardwareAccelerated = info.isHardwareAccelerated,
                softwareOnly = info.isSoftwareOnly,
                vendor = info.isVendor,
                vendorFamily = CodecName.vendorFamily(info.name),
                maxWidth = video?.supportedWidths?.upper ?: 0,
                maxHeight = video?.supportedHeights?.upper ?: 0,
                profileLevels = profileLevels,
            )
        }
    }
}