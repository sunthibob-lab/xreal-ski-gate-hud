package com.skigatehud.app

import android.content.Context
import android.view.View
import com.skigatehud.app.glasses.CanvasSceneView
import com.skigatehud.core.SceneBuilder
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.TransparencyTest.Method

/**
 * Makes the view that draws the treadmill scene, with the rendering method chosen in the
 * transparency test (OpenGL on opaque black by default). Which method shows the room clearly
 * through the glasses is only known after the user has looked; see docs/SEE_THROUGH_TEST.md.
 */
object SceneViews {
    fun create(ctx: Context, method: Method, holder: SnapshotHolder): View = when (method) {
        Method.GL_BLACK -> CourseGLView(ctx).apply { attach { t -> frame(holder, t) } }
        Method.GL_ALPHA -> CourseGLView(ctx).apply { makeTranslucent(); attach { t -> frame(holder, t) } }
        Method.CANVAS_BLACK -> CanvasSceneView(ctx) { frame(holder, holder.get().elapsedSeconds) }
    }

    /** Eye distance used for side-by-side 3D (a typical adult value, not measured). */
    const val IPD_M = 0.063f

    /** The treadmill scene with the user's glasses calibration and side-by-side setting applied. */
    fun frame(holder: SnapshotHolder, animTime: Double): SceneFrame =
        SceneBuilder.build(holder.get(), animTime).copy(
            stereoIpdM = if (AppPrefs.sideBySide) IPD_M else 0f,
            calibration = AppPrefs.calibration.takeUnless { it.isDefault },
        )

    /** Called once per UI frame: the canvas view only redraws when asked; GL views draw continuously. */
    fun frame(v: View?) { if (v is CanvasSceneView) v.invalidate() }

    fun resume(v: View?) { (v as? CourseGLView)?.onResume() }
    fun pause(v: View?) { (v as? CourseGLView)?.onPause() }

    fun frames(v: View?): Long? = (v as? CourseGLView)?.renderer?.frameCount ?: (v as? CanvasSceneView)?.framesDrawn

    fun isTransparent(method: Method) = method == Method.GL_ALPHA
}
