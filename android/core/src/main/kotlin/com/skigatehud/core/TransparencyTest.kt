package com.skigatehud.core

/**
 * Minimal optical see-through test: one red and one blue 3D pole, nothing else, on a cleared
 * background. Used to find, on the real glasses, which way of sending frames keeps the real room
 * visible. [analyze] checks what the app actually rendered (read back from the frame buffer), so a
 * failure can be split into "the app drew a non-black background" vs "the display path or optics".
 */
object TransparencyTest {
    /** Ways of producing the frame that the test compares (see TransparencyTestActivity). */
    enum class Method(val label: String, val explain: String) {
        GL_BLACK("OpenGL, opaque black", "The AR Preview's method: GLES 3 surface cleared to (0,0,0,1)."),
        CANVAS_BLACK("Plain Android view, black", "No OpenGL: a normal view painted #000000 with two poles."),
        GL_ALPHA("OpenGL, transparent (alpha 0)", "Translucent GL surface cleared to (0,0,0,0) in a transparent window. Anything behind the app window (e.g. the launcher) can show through."),
    }

    const val POLE_DISTANCE_M = 3f
    const val POLE_GAP_M = 1f
    const val POLE_HEIGHT_M = 1.8f
    const val POLE_THICK_M = 0.06f
    const val EYE_HEIGHT_M = 1.6f

    /** The two poles 3 m ahead, 1 m apart, standing on the ground 1.6 m below the eye. */
    fun scene(fovYDeg: Float, stereoIpdM: Float = 0f): SceneFrame {
        val r = SceneStyle.RED; val b = SceneStyle.BLUE
        val h = POLE_HEIGHT_M; val t = POLE_THICK_M; val z = -POLE_DISTANCE_M
        val boxes = listOf(
            BoxItem(-POLE_GAP_M / 2, h / 2, z, t, h, t, r[0], r[1], r[2], 1f),
            BoxItem(POLE_GAP_M / 2, h / 2, z, t, h, t, b[0], b[1], b[2], 1f),
        )
        return SceneFrame(CameraPose(0f, EYE_HEIGHT_M, 0f, 0f, EYE_HEIGHT_M, -10f), boxes,
            fogStart = 1000f, fogEnd = 2000f, far = 50f, fovYDeg = fovYDeg, stereoIpdM = stereoIpdM)
    }

    /** What a rendered frame contains. [dimGlow] = not black, not a gate colour, at most 40/255 per channel (e.g. a dark-grey background). */
    data class PixelReport(val total: Int, val pureBlack: Int, val dimGlow: Int, val red: Int, val blue: Int, val other: Int, val transparent: Int) {
        val blackShare get() = if (total == 0) 0.0 else pureBlack.toDouble() / total
        /** Background clean: everything that is not pole colour is exactly black (or fully transparent). */
        val backgroundClean get() = dimGlow == 0 && other <= total / 1000
        fun describe(): String = String.format(java.util.Locale.US,
            "%.1f%% pure black%s, red %d px, blue %d px, dim non-black %d px, other %d px",
            blackShare * 100, if (transparent > 0) " (incl. $transparent fully transparent)" else "", red, blue, dimGlow, other)
    }

    /** Classifies ARGB pixels (as read back from the app's own frame). Alpha 0 counts as black: it adds no light. */
    fun analyze(argb: IntArray): PixelReport {
        var black = 0; var dim = 0; var red = 0; var blue = 0; var other = 0; var transp = 0
        for (p in argb) {
            val a = p ushr 24; val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            when {
                a == 0 -> { black++; transp++ }
                r == 0 && g == 0 && b == 0 -> black++
                // Gate colours, including their dim anti-aliased edges.
                r > 6 && r > g * 2 && r > b * 2 -> red++
                b > 6 && b > r * 2 && b > g -> blue++
                r <= 40 && g <= 40 && b <= 40 -> dim++
                else -> other++
            }
        }
        return PixelReport(argb.size, black, dim, red, blue, other, transp)
    }
}
