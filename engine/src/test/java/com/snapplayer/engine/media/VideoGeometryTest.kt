package com.snapplayer.engine.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoGeometryTest {

    @Test
    fun `normalize rotation`() {
        assertEquals(0, VideoGeometry.normalizeRotation(0))
        assertEquals(90, VideoGeometry.normalizeRotation(90))
        assertEquals(90, VideoGeometry.normalizeRotation(450))
        assertEquals(90, VideoGeometry.normalizeRotation(-270))
        assertEquals(180, VideoGeometry.normalizeRotation(180))
        assertEquals(270, VideoGeometry.normalizeRotation(270))
    }

    @Test
    fun `display size swaps axes for 90 and 270`() {
        assertEquals(1920, VideoGeometry.displayWidth(1920, 1080, 0))
        assertEquals(1080, VideoGeometry.displayHeight(1920, 1080, 0))
        // Phone portrait video: coded 1920x1080 with rotation 90 → display 1080x1920.
        assertEquals(1080, VideoGeometry.displayWidth(1920, 1080, 90))
        assertEquals(1920, VideoGeometry.displayHeight(1920, 1080, 90))
        assertEquals(1080, VideoGeometry.displayWidth(1920, 1080, 270))
        assertEquals(1920, VideoGeometry.displayHeight(1920, 1080, 270))
    }

    @Test
    fun `rotation 180 keeps axes`() {
        assertEquals(1920, VideoGeometry.displayWidth(1920, 1080, 180))
        assertEquals(1080, VideoGeometry.displayHeight(1920, 1080, 180))
    }

    @Test
    fun `display aspect accounts for rotation`() {
        assertEquals(16f / 9f, VideoGeometry.displayAspect(1920, 1080, 0), 1e-6f)
        assertEquals(9f / 16f, VideoGeometry.displayAspect(1920, 1080, 90), 1e-6f)
    }

    @Test
    fun `gl rotation is negated for android clockwise semantics`() {
        assertEquals(0, VideoGeometry.glRotationDegrees(0))
        assertEquals(-90, VideoGeometry.glRotationDegrees(90))
        assertEquals(-270, VideoGeometry.glRotationDegrees(270))
    }

    @Test
    fun `fit scale letterboxes the right axis`() {
        // 16:9 landscape video into a 9:16 portrait window: the video is
        // wider than the window, so width binds (sx = 1) and height shrinks.
        // The displayed quad is 1080 x 607 (a wide rectangle), not a tall sliver.
        val (sx, sy) = VideoGeometry.fitScale(16f / 9f, 1080, 1920)
        assertEquals(1f, sx, 1e-6f)
        assertEquals((9f / 16f) / (16f / 9f), sy, 1e-6f)

        // 9:16 portrait video into a 16:9 landscape window: the video is
        // taller than the window, so height binds (sy = 1) and width shrinks.
        val (sxP, syP) = VideoGeometry.fitScale(9f / 16f, 1920, 1080)
        assertEquals((9f / 16f) / (16f / 9f), sxP, 1e-6f)
        assertEquals(1f, syP, 1e-6f)

        // 16:9 video into a 16:9 window → both 1.
        val (sx2, sy2) = VideoGeometry.fitScale(16f / 9f, 1920, 1080)
        assertEquals(1f, sx2, 1e-6f)
        assertEquals(1f, sy2, 1e-6f)

        // Unknown sizes → full viewport.
        val (sx3, sy3) = VideoGeometry.fitScale(16f / 9f, 0, 0)
        assertEquals(1f, sx3, 1e-6f)
        assertEquals(1f, sy3, 1e-6f)
    }

    @Test
    fun `fit scale keeps video aspect in pixels`() {
        // 1280x720 video (aspect 1.778) into a 1440x3168 portrait window:
        // quad pixels = (sx*1440, sy*3168) must keep the 1.778 aspect and fit.
        val (sx, sy) = VideoGeometry.fitScale(1280f / 720f, 1440, 3168)
        val wPx = sx * 1440f
        val hPx = sy * 3168f
        assertEquals(1280f / 720f, wPx / hPx, 1e-4f)
        // width binds → fills window width exactly.
        assertEquals(1440f, wPx, 1e-3f)
        // height is the letterboxed (smaller) dimension.
        assertTrue(hPx < 3168f)
    }

    @Test
    fun `rotation detection trusts metadata then size swap`() {
        assertEquals(90, VideoGeometry.detectRotation(90, 0, 1920, 1080, 1080, 1920))
        assertEquals(90, VideoGeometry.detectRotation(0, 90, 1920, 1080, 0, 0))
        // No metadata but retriever reports portrait while coded is landscape → infer 90.
        assertEquals(90, VideoGeometry.detectRotation(0, 0, 1920, 1080, 1080, 1920))
        // Coded portrait, no rotation → 0.
        assertEquals(0, VideoGeometry.detectRotation(0, 0, 1080, 1920, 1080, 1920))
    }
}
