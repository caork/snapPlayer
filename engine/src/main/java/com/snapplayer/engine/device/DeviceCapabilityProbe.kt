package com.snapplayer.engine.device

import android.os.Build
import com.snapplayer.engine.codec.HardwareCodecSelector
import com.snapplayer.engine.codec.MimeTypes
import com.snapplayer.engine.codec.VendorFamily

class DeviceCapabilityProbe(
    private val selector: HardwareCodecSelector = HardwareCodecSelector(),
) {
    fun probe(): DeviceCapabilityReport {
        val videoDec = selector.listVideoDecoders()
        val audioDec = selector.listAudioDecoders()
        val qVideo = videoDec.filter { it.vendorFamily == VendorFamily.QUALCOMM }
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""
        val hardware = Build.HARDWARE
        val likelySnapdragon = listOf(soc, hardware, Build.BOARD, Build.HARDWARE)
            .any { it.contains("qcom", true) || it.contains("lahaina") || it.contains("taro") ||
                it.contains("kalama") || it.contains("pineapple") || it.contains("sun") }

        val notes = buildList {
            if (qVideo.isEmpty()) {
                add("No Qualcomm video decoders enumerated; any hardware decoder is still accepted.")
            }
            if (videoDec.none { it.supportsHardwareDecode }) {
                add("No hardware video decoders — SnapPlayer will refuse to play.")
            }
            if (Build.VERSION.SDK_INT < 31) {
                add("API ${Build.VERSION.SDK_INT}: vendor extension probe requires API 31+.")
            }
            if (audioDec.none { it.supportsHardwareDecode }) {
                add("No hardware audio decoders — files with audio will play without sound.")
            }
        }

        return DeviceCapabilityReport(
            manufacturer = Build.MANUFACTURER,
            device = "${Build.BRAND} ${Build.MODEL}",
            hardware = hardware,
            socModel = soc,
            sdkInt = Build.VERSION.SDK_INT,
            likelySnapdragon = likelySnapdragon || qVideo.isNotEmpty(),
            hasQualcommVideoDecoder = qVideo.isNotEmpty(),
            hardwareHevcDecoder = qVideo.any { it.mime.equals(MimeTypes.HEVC, true) },
            hardwareAvcDecoder = qVideo.any { it.mime.equals(MimeTypes.AVC, true) },
            hardwareAv1Decoder = qVideo.any { it.mime.equals(MimeTypes.AV1, true) },
            hardwareAvp9Decoder = qVideo.any { it.mime.equals(MimeTypes.VP9, true) },
            hardwareAacDecoder = audioDec.any {
                it.mime.equals(MimeTypes.AAC, true) && it.supportsHardwareDecode
            },
            vendorExtensionsApi = Build.VERSION.SDK_INT >= 31,
            videoDecoders = videoDec,
            audioDecoders = audioDec,
            notes = notes,
        )
    }
}