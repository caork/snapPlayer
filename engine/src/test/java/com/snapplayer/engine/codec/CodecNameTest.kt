package com.snapplayer.engine.codec

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecNameTest {

    @Test
    fun `qualcomm names classify as qualcomm`() {
        for (name in listOf(
            "c2.qti.vdec.avc",
            "c2.qti.vdec.hevc",
            "c2.qti.avc.decoder",
            "c2.qti.hevc.decoder",
            "OMX.qcom.video.decoder.avc",
            "OMX.qcom.video.decoder.hevc",
            "c2.qti.aac.decoder",
        )) {
            assertEquals("$name should be QUALCOMM", VendorFamily.QUALCOMM, CodecName.vendorFamily(name))
            assertTrue("$name should be isQualcomm", CodecName.isQualcomm(name))
            assertFalse("$name should not look software", CodecName.looksLikeSoftware(name))
        }
    }

    @Test
    fun `aosp codecs classify as google software`() {
        for (name in listOf(
            "c2.android.avc.decoder",
            "c2.android.hevc.decoder",
            "OMX.google.h264.decoder",
            "c2.android.aac.decoder",
        )) {
            assertEquals("$name should be GOOGLE_SOFTWARE", VendorFamily.GOOGLE_SOFTWARE, CodecName.vendorFamily(name))
            assertTrue("$name should be isGoogleAosp", CodecName.isGoogleAosp(name))
            assertTrue("$name should look software", CodecName.looksLikeSoftware(name))
            assertFalse("$name should not be Qualcomm", CodecName.isQualcomm(name))
        }
    }

    @Test
    fun `other vendors classify distinctly`() {
        assertEquals(VendorFamily.MEDIATEK, CodecName.vendorFamily("c2.mtk.avc.decoder"))
        assertEquals(VendorFamily.MEDIATEK, CodecName.vendorFamily("c2.mediatek.avc.decoder"))
        assertEquals(VendorFamily.EXYNOS, CodecName.vendorFamily("c2.sec.avc.decoder"))
        assertEquals(VendorFamily.EXYNOS, CodecName.vendorFamily("OMX.Exynos.avc.dec"))
        assertEquals(VendorFamily.UNKNOWN, CodecName.vendorFamily("vendor.unknown.codec"))
    }

    @Test
    fun `software markers look like software`() {
        assertTrue(CodecName.looksLikeSoftware("c2.android.avc.decoder"))
        assertTrue(CodecName.looksLikeSoftware("OMX.google.h264.decoder"))
        assertTrue(CodecName.looksLikeSoftware("omx.google.vp8.decoder"))
        assertFalse(CodecName.looksLikeSoftware("c2.qti.vdec.hevc"))
    }
}