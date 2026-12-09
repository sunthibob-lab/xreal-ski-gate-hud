package com.skigatehud.app.glasses

import android.app.Activity
import android.app.Presentation
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.skigatehud.app.CourseGLView
import com.skigatehud.app.ui.Style
import com.skigatehud.core.SceneFrame

/**
 * Shows a [SceneFrame] on a separate presentation display (the glasses, when Android offers them as
 * one) with a one-line HUD. When there is none, [display] is null and the glasses can only mirror the
 * phone screen. Nothing here detects what kind of glasses are attached.
 */
class GlassesOutput(private val activity: Activity, private val frame: () -> SceneFrame) {
    private var presentation: Presentation? = null
    var gl: CourseGLView? = null; private set
    private var hud: TextView? = null
    var display: Display? = null; private set

    fun show() {
        if (presentation != null) return
        val d = presentationDisplay(activity) ?: return
        display = d
        presentation = object : Presentation(activity, d) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val v = CourseGLView(context).apply { attachOnDemand { frame() } }
                val t = Style.text(context, "", 12f, Color.argb(200, 230, 235, 240), Style.MEDIUM).apply { setPadding(Style.dp(activity, 16), Style.dp(activity, 10), 0, 0) }
                setContentView(FrameLayout(context).apply {
                    setBackgroundColor(Color.BLACK)
                    addView(v, FrameLayout.LayoutParams(-1, -1)); addView(t, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
                })
                gl = v; hud = t
            }
            override fun onStart() { super.onStart(); gl?.onResume() }
            override fun onStop() { gl?.onPause(); super.onStop() }
        }.apply { setOnDismissListener { presentation = null; gl = null; hud = null; this@GlassesOutput.display = null }; show() }
    }

    fun requestRender() { gl?.requestRender() }
    fun setHud(s: String) { hud?.text = s }
    fun dismiss() { presentation?.dismiss(); presentation = null }

    companion object {
        fun presentationDisplay(a: Activity): Display? =
            a.getSystemService(DisplayManager::class.java)?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)?.firstOrNull()
    }
}
