package com.snapplayer.engine

/**
 * Thrown when playback cannot stay on hardware decoders / GPU.
 * Callers must surface this to the user. Never catch and switch to
 * software codecs.
 */
open class HardwareOnlyException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

class HardwareVideoDecoderRequiredException(mime: String) :
    HardwareOnlyException("No hardware video decoder exposed for $mime on this device.")

class HardwareAudioDecoderRequiredException(mime: String) :
    HardwareOnlyException("No hardware audio decoder exposed for $mime on this device.")

class SoftwareCodecRejectedException(codecName: String) :
    HardwareOnlyException("Rejected software / AOSP codec: $codecName")

class NoVideoTrackException :
    HardwareOnlyException("The container has no video track. SnapPlayer plays video files.")

class PlaybackUnavailableException(message: String, cause: Throwable? = null) :
    HardwareOnlyException(message, cause)