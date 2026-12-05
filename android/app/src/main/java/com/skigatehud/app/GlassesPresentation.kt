package com.skigatehud.app

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.view.WindowManager

/**
 * Full-screen course + HUD on a secondary display. When the XREAL glasses are
 * exposed to Android as a presentation display, the course goes there and the
 * Beam Pro / phone screen stays free as the controller.
 */
class GlassesPresentation(
    outerContext: Context,
    display: Display,
    private val holder: SnapshotHolder,
) : Presentation(outerContext, display) {

    private var glView: CourseGLView? = null
    var hud: HudBinder? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.presentation_glasses)
        glView = findViewById<CourseGLView>(R.id.glView).also { it.attach(holder) }
        hud = HudBinder(findViewById(R.id.hud))
    }

    override fun onStart() {
        super.onStart()
        glView?.onResume()
    }

    override fun onStop() {
        glView?.onPause()
        super.onStop()
    }
}
