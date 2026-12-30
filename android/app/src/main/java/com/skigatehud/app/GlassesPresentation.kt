package com.skigatehud.app

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Display
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Full-screen treadmill gates + HUD on a secondary display. When the XREAL glasses are exposed to
 * Android as a presentation display, the gates go there and the Beam Pro / phone screen stays free
 * as the controller.
 */
class GlassesPresentation(
    outerContext: Context,
    display: Display,
    private val holder: SnapshotHolder,
) : Presentation(outerContext, display) {

    var sceneView: View? = null; private set
    var hud: HudBinder? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val method = AppPrefs.glassesMethod
        val transparent = SceneViews.isTransparent(method)
        if (transparent) window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        val v = SceneViews.create(context, method, holder)
        val hudView = LayoutInflater.from(context).inflate(R.layout.view_hud, null)
        setContentView(FrameLayout(context).apply {
            setBackgroundColor(if (transparent) Color.TRANSPARENT else Color.BLACK)
            addView(v, FrameLayout.LayoutParams(-1, -1))
            addView(hudView, FrameLayout.LayoutParams(-1, -1))
        })
        sceneView = v
        hud = HudBinder(hudView)
    }

    override fun onStart() {
        super.onStart()
        SceneViews.resume(sceneView)
    }

    override fun onStop() {
        SceneViews.pause(sceneView)
        super.onStop()
    }
}
