package com.snapplayer.engine.codec

import android.media.MediaCodec
import android.media.MediaCodecList
import android.os.Build
import com.snapplayer.engine.HardwareAudioDecoderRequiredException
import com.snapplayer.engine.HardwareVideoDecoderRequiredException
import com.snapplayer.engine.SoftwareCodecRejectedException

/**
 * Enumerates [MediaCodecList] and picks a *hardware* decoder by policy.
 *
 * Never use [MediaCodec.createDecoderByType] as the source of truth; finish
 * with [MediaCodec.createByCodecName]. Video decode prefers Qualcomm; audio
 * decode accepts any hardware vendor codec (the DSP / codec block on the SoC).
 * Software codecs are rejected outright — SnapPlayer is hardware-only.
 */
class HardwareCodecSelector(
    private val flags: Flags = Flags(),
    private val codecInfos: () -> Array<android.media.MediaCodecInfo> = {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
    },
) {

    data class Flags(
        /** Video decode must be hardware; Qualcomm preferred. */
        val requireHardwareVideo: Boolean = true,
        val preferQualcommVideo: Boolean = true,
        /** Audio decode must be hardware; vendor not restricted. */
        val requireHardwareAudio: Boolean = true,
        val allowSoftware: Boolean = false,
    )

    fun listVideoDecoders(mime: String? = null): List<CodecCandidate> =
        listCandidates(encoder = false, mime = mime).filter { it.mime.startsWith("video/") }

    fun listAudioDecoders(mime: String? = null): List<CodecCandidate> =
        listCandidates(encoder = false, mime = mime).filter { it.mime.startsWith("audio/") }

    fun listCandidates(encoder: Boolean, mime: String? = null): List<CodecCandidate> {
        return codecInfos()
            .asSequence()
            .filter { it.isEncoder == encoder }
            .flatMap { info ->
                val types = info.supportedTypes
                val selected = if (mime == null) {
                    types.asList()
                } else {
                    types.filter { it.equals(mime, ignoreCase = true) }
                }
                selected.map { type -> CodecCandidate.from(info, type) }
            }
            .filter { candidate -> accept(candidate) }
            .sortedWith(compareByDescending<CodecCandidate> { score(it) }.thenBy { it.name })
            .toList()
    }

    /**
     * Pick a hardware decoder for [mime]. [width]/[height] are the coded frame
     * size; a candidate that cannot decode that size is skipped (with a
     * resolution-fallback to the full list when nothing fits).
     */
    fun selectVideoDecoder(mime: String, width: Int = 0, height: Int = 0): CodecCandidate {
        val all = listVideoDecoders(mime)
        val sized = if (width > 0 && height > 0) {
            all.filter { it.supportsSize(width, height) }.ifEmpty { all }
        } else {
            all
        }
        val picked = sized.firstOrNull()
            ?: throw HardwareVideoDecoderRequiredException(mime)
        rejectSoftware(picked)
        if (flags.requireHardwareVideo && !picked.hardwareAccelerated) {
            throw SoftwareCodecRejectedException(picked.name)
        }
        if (flags.preferQualcommVideo && !picked.isQualcomm) {
            // Any hardware decoder is acceptable for playback; Qualcomm is only
            // a preference, unlike the encoder policy in SnapConverter.
        }
        return picked
    }

    fun selectAudioDecoder(mime: String): CodecCandidate {
        val picked = listAudioDecoders(mime).firstOrNull()
            ?: throw HardwareAudioDecoderRequiredException(mime)
        rejectSoftware(picked)
        if (flags.requireHardwareAudio && !picked.hardwareAccelerated) {
            throw SoftwareCodecRejectedException(picked.name)
        }
        return picked
    }

    fun createByName(candidate: CodecCandidate): MediaCodec {
        rejectSoftware(candidate)
        return MediaCodec.createByCodecName(candidate.name)
    }

    fun probeVendorParameters(codec: MediaCodec): List<String> {
        if (Build.VERSION.SDK_INT < 31) return emptyList()
        return runCatching { codec.supportedVendorParameters.toList() }.getOrDefault(emptyList())
    }

    fun hasHardwareVideoDecoder(mime: String): Boolean =
        listVideoDecoders(mime).any { it.hardwareAccelerated && !it.softwareOnly }

    fun hasHardwareAudioDecoder(mime: String): Boolean =
        listAudioDecoders(mime).any { it.hardwareAccelerated && !it.softwareOnly }

    private fun accept(candidate: CodecCandidate): Boolean {
        if (!flags.allowSoftware) {
            if (candidate.softwareOnly) return false
            if (CodecName.isGoogleAosp(candidate.name)) return false
            if (CodecName.looksLikeSoftware(candidate.name)) return false
        }
        return true
    }

    private fun score(candidate: CodecCandidate): Int {
        var s = 0
        if (candidate.hardwareAccelerated) s += 50
        if (candidate.vendor) s += 20
        if (candidate.isQualcomm && flags.preferQualcommVideo) s += 100
        if (candidate.name.contains("c2.qti", ignoreCase = true)) s += 15
        if (candidate.softwareOnly) s -= 1000
        return s
    }

    private fun rejectSoftware(candidate: CodecCandidate) {
        if (flags.allowSoftware) return
        if (candidate.softwareOnly || CodecName.isGoogleAosp(candidate.name) ||
            CodecName.looksLikeSoftware(candidate.name)
        ) {
            throw SoftwareCodecRejectedException(candidate.name)
        }
    }
}