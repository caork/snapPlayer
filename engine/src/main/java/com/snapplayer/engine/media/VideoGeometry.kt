package com.snapplayer.engine.media

/**
 * Display orientation for container-rotated video.
 *
 * Phone cameras often store 1920×1080 buffers with rotation=90, which players
 * show as 1080×1920 portrait. The player must map the coded size through the
 * rotation to pick the display aspect ratio for GL letterboxing.
 */
object VideoGeometry {

    fun normalizeRotation(degrees: Int): Int {
        var d = degrees % 360
        if (d < 0) d += 360
        return when (d) {
            in 45..134 -> 90
            in 135..224 -> 180
            in 225..314 -> 270
            else -> 0
        }
    }

    fun detectRotation(
        extractorRotation: Int,
        retrieverRotation: Int,
        codedWidth: Int,
        codedHeight: Int,
        retrieverWidth: Int,
        retrieverHeight: Int,
    ): Int {
        val meta = sequenceOf(retrieverRotation, extractorRotation)
            .map { normalizeRotation(it) }
            .firstOrNull { it != 0 }
            ?: 0

        if (codedWidth <= 0 || codedHeight <= 0) return meta

        val codedPortrait = codedHeight > codedWidth
        val retrieverHasSize = retrieverWidth > 0 && retrieverHeight > 0
        val retrieverPortrait = retrieverHasSize && retrieverHeight > retrieverWidth

        if (meta != 0) {
            val displayPortrait = if (meta % 180 != 0) !codedPortrait else codedPortrait
            if (retrieverHasSize && displayPortrait != retrieverPortrait) {
                return if (retrieverPortrait != codedPortrait) 90 else 0
            }
            return meta
        }

        if (retrieverHasSize && codedPortrait != retrieverPortrait) {
            return 90
        }
        return 0
    }

    fun displayWidth(codedWidth: Int, codedHeight: Int, rotation: Int): Int =
        if (normalizeRotation(rotation) % 180 != 0) codedHeight else codedWidth

    fun displayHeight(codedWidth: Int, codedHeight: Int, rotation: Int): Int =
        if (normalizeRotation(rotation) % 180 != 0) codedWidth else codedHeight

    fun displayAspect(codedWidth: Int, codedHeight: Int, rotation: Int): Float {
        if (codedWidth <= 0 || codedHeight <= 0) return 1f
        return displayWidth(codedWidth, codedHeight, rotation).toFloat() /
            displayHeight(codedWidth, codedHeight, rotation).toFloat()
    }

    /**
     * Android KEY_ROTATION is clockwise. OpenGL render to a window rotates
     * counter-clockwise, so the shader needs the negated value.
     */
    fun glRotationDegrees(androidRotation: Int): Int = -normalizeRotation(androidRotation)

    /**
     * Returns (sx, sy) for the letterbox uniform so the video is aspect-fit
     * inside the window. The quad (full-viewport, ±1 in clip space) is scaled
     * by (sx, sy); in pixels it becomes (sx*windowWidth, sy*windowHeight), so
     * the binding axis keeps scale 1 and the other shrinks:
     * - video wider than window  (videoAspect > windowAspect): width binds,
     *   sx = 1, sy = windowAspect / videoAspect  → wide letterbox.
     * - video taller than window (videoAspect < windowAspect): height binds,
     *   sx = videoAspect / windowAspect, sy = 1  → tall letterbox.
     */
    fun fitScale(
        videoAspect: Float,
        windowWidth: Int,
        windowHeight: Int,
    ): Pair<Float, Float> {
        if (videoAspect <= 0f || windowWidth <= 0 || windowHeight <= 0) return 1f to 1f
        val windowAspect = windowWidth.toFloat() / windowHeight.toFloat()
        return if (videoAspect > windowAspect) {
            1f to (windowAspect / videoAspect)
        } else {
            (videoAspect / windowAspect) to 1f
        }
    }
}