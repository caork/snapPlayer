package com.snapplayer.app

import android.app.Application
import com.snapplayer.engine.codec.HardwareCodecSelector
import com.snapplayer.engine.device.DeviceCapabilityProbe
import com.snapplayer.engine.video.VideoEngine

class SnapPlayerApp : Application() {
    lateinit var engine: VideoEngine
        private set
    lateinit var capabilityProbe: DeviceCapabilityProbe
        private set

    override fun onCreate() {
        super.onCreate()
        val selector = HardwareCodecSelector()
        engine = VideoEngine(this, selector)
        capabilityProbe = DeviceCapabilityProbe(selector)
    }
}