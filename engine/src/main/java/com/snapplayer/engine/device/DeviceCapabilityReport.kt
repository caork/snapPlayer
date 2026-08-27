package com.snapplayer.engine.device

import com.snapplayer.engine.codec.CodecCandidate

data class DeviceCapabilityReport(
    val manufacturer: String,
    val device: String,
    val hardware: String,
    val socModel: String,
    val sdkInt: Int,
    val likelySnapdragon: Boolean,
    val hasQualcommVideoDecoder: Boolean,
    val hardwareHevcDecoder: Boolean,
    val hardwareAvcDecoder: Boolean,
    val hardwareAv1Decoder: Boolean,
    val hardwareAvp9Decoder: Boolean,
    val hardwareAacDecoder: Boolean,
    val vendorExtensionsApi: Boolean,
    val videoDecoders: List<CodecCandidate>,
    val audioDecoders: List<CodecCandidate>,
    val notes: List<String>,
) {
    val v1Supported: Boolean
        get() = videoDecoders.any { it.supportsHardwareDecode }

    val summaryLine: String
        get() = when {
            !v1Supported ->
                "This device exposes no hardware video decoders. SnapPlayer cannot play on it."
            hasQualcommVideoDecoder && hardwareHevcDecoder ->
                "Qualcomm hardware decode ready (HEVC + AVC + more)."
            hasQualcommVideoDecoder ->
                "Qualcomm hardware decode ready."
            else ->
                "Hardware decoders found (non-Qualcomm vendor)."
        }
}