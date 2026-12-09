package com.skigatehud.core

/**
 * The test pattern of the AR calibration screen, on black (transparent on the glasses):
 *
 * - a thin white HORIZON line 400 m ahead at eye height: with the head level it lies on the real
 *   horizon of flat ground (calibrate roll and vertical centre against a level real horizon);
 * - a yellow CROSS 6 m ahead in the view centre (calibrate centre; in side-by-side 3D, the eye offset
 *   until the two images fuse into one cross);
 * - one red giant-slalom GATE [gateDistanceM] ahead, [gateWidthM] between the outer poles, standing on
 *   flat ground [eyeHeightM] below the eyes (calibrate size against a real object of the same width at
 *   the same distance);
 * - white ground BARS across the view every 5 m up to 30 m (judge distance against the real ground).
 *
 * World: +x right, +y up, the viewer looks along −z from (0, eyeHeight, +distanceOffset).
 */
object CalibrationScene {
    const val HORIZON_M = 400f
    const val CROSS_M = 6f

    fun build(cal: ArCalibration, fovYDeg: Float, stereoIpdM: Float = 0f, gateDistanceM: Float = 10f,
              gateWidthM: Float = 4f, eyeHeightM: Float = 1.7f): SceneFrame {
        val boxes = ArrayList<BoxItem>()
        val w = SceneStyle.WHITE; val y = SceneStyle.FINISH_BANNER; val r = SceneStyle.RED
        // Horizon: 0.6 m tall at 400 m ≈ 0.09°, i.e. a few pixels on a 1080p glasses display.
        boxes += BoxItem(0f, eyeHeightM, -HORIZON_M, 900f, 0.6f, 0.6f, w[0], w[1], w[2], 0.85f)
        // Cross.
        boxes += BoxItem(0f, eyeHeightM, -CROSS_M, 0.5f, 0.025f, 0.02f, y[0], y[1], y[2], 1f)
        boxes += BoxItem(0f, eyeHeightM, -CROSS_M, 0.025f, 0.5f, 0.02f, y[0], y[1], y[2], 1f)
        // Gate: per side two poles 0.75 m apart with a panel between them (as GeoSceneBuilder draws).
        val half = gateWidthM / 2; val pw = minOf(0.75f, half * 0.45f); val ph = 1.8f; val t = 0.05f
        for (side in floatArrayOf(-1f, 1f)) {
            val outer = side * half; val inner = side * (half - pw)
            boxes += BoxItem(outer, ph / 2, -gateDistanceM, t, ph, t, r[0], r[1], r[2], 1f)
            boxes += BoxItem(inner, ph / 2, -gateDistanceM, t, ph, t, r[0], r[1], r[2], 1f)
            boxes += BoxItem((outer + inner) / 2, ph - 0.35f, -gateDistanceM, pw, 0.5f, 0.02f, r[0], r[1], r[2], 0.95f)
        }
        // Distance bars on the ground.
        for (d in 5..30 step 5) boxes += BoxItem(0f, 0.01f, -d.toFloat(), 1.2f, 0.02f, 0.06f, w[0], w[1], w[2], 0.55f)
        val z = cal.distanceOffsetM
        val cam = CameraPose(0f, eyeHeightM, z, 0f, eyeHeightM, z - 10f)
        return SceneFrame(cam, boxes, fogStart = 2000f, fogEnd = 4000f, far = 600f,
            fovYDeg = cal.scaledFovYDeg(fovYDeg), stereoIpdM = stereoIpdM, calibration = cal.takeIf { !it.isDefault })
    }
}
