package com.skigatehud.app

import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Button
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Renders the phone/Beam Pro controller layout (views only; GL content is not drawn on the JVM). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w891dp-h411dp-land-xhdpi")
class LayoutScreenshotTest {
    @Test fun captureControllerScreen() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val out = File("build/screenshots").apply { mkdirs() }

        fun shot(name: String) {
            val root = a.window.decorView
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            FileOutputStream(File(out, name)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val dv = dialog.window!!.decorView
        val dBmp = Bitmap.createBitmap(dv.width.coerceAtLeast(1), dv.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        dv.draw(Canvas(dBmp))
        FileOutputStream(File(out, "safety_dialog.png")).use { dBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        a.findViewById<Button>(R.id.btnCourse).performClick()
        a.findViewById<Button>(R.id.btnStartPause).performClick()
        repeat(60 * 7) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS) }
        shot("controller_running.png")
    }
}
