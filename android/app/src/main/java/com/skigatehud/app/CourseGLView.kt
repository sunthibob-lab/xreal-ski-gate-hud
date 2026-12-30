package com.skigatehud.app

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/** GLSurfaceView configured for GLES 3.0 with 4x MSAA when the device offers it. */
class CourseGLView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    GLSurfaceView(context, attrs) {

    var renderer: GateRenderer? = null; private set

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(MsaaConfigChooser())
        preserveEGLContextOnPause = true
    }

    /** True after [makeTranslucent]: the surface has an alpha channel and is cleared to (0,0,0,0). */
    var translucent = false; private set

    /**
     * Gives this view an RGBA surface composited with alpha, on top of the window, cleared to
     * transparent black. Must be called before attach. Used only by the transparency test and,
     * once the user has confirmed it on the glasses, by the treadmill view.
     */
    fun makeTranslucent() {
        check(renderer == null) { "makeTranslucent before attach" }
        translucent = true
        setEGLConfigChooser(MsaaConfigChooser(alpha = true))
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
    }

    fun attach(holder: SnapshotHolder) = attach(GateRenderer(holder))

    /** Geo/course views: [source] builds a frame on the GL thread (must be thread-safe). */
    fun attach(source: (Double) -> com.skigatehud.core.SceneFrame) = attach(GateRenderer(source))

    /** Like [attach], but draws only when [requestRender] is called (static scenes, e.g. the map). */
    fun attachOnDemand(source: (Double) -> com.skigatehud.core.SceneFrame) = attach(GateRenderer(source), continuous = false)

    private fun attach(r: GateRenderer, continuous: Boolean = true) {
        if (renderer != null) return
        if (translucent) r.clearAlpha = 0f
        renderer = r.also { setRenderer(it) }
        renderMode = if (continuous) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
    }

    /** Tries RGB888 + depth + 4x MSAA, then falls back to no MSAA. */
    private class MsaaConfigChooser(private val alpha: Boolean = false) : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val es3Bit = 0x40 // EGL_OPENGL_ES3_BIT_KHR
            fun attribs(samples: Int) = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, if (alpha) 8 else 0,
                EGL10.EGL_DEPTH_SIZE, 16,
                EGL10.EGL_RENDERABLE_TYPE, es3Bit,
                EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0,
                EGL10.EGL_SAMPLES, samples,
                EGL10.EGL_NONE,
            )
            for (samples in intArrayOf(4, 0)) {
                val configs = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                if (egl.eglChooseConfig(display, attribs(samples), configs, 1, count) && count[0] > 0) {
                    return configs[0]!!
                }
            }
            throw IllegalStateException("No OpenGL ES 3 EGL config available")
        }
    }
}
