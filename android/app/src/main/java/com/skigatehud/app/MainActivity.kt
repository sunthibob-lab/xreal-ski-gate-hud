package com.skigatehud.app

import android.app.Activity
import android.app.AlertDialog
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import com.skigatehud.core.RunSession
import com.skigatehud.core.RunStatus
import com.skigatehud.core.CourseLevel
import kotlin.math.roundToInt

/**
 * Controller screen + (optionally) course renderer.
 *
 * Simulation runs on the UI thread, driven by Choreographer at display rate.
 * Each frame it publishes an immutable snapshot that the GL threads render.
 */
class MainActivity : Activity(), Choreographer.FrameCallback {

    private val session = RunSession(CourseLevel.BEGINNER)
    private val holder = SnapshotHolder(session.snapshot())

    private lateinit var glView: CourseGLView
    private lateinit var phoneHud: HudBinder
    private lateinit var glassesActive: TextView
    private lateinit var btnStartPause: Button
    private lateinit var btnCourse: Button
    private lateinit var txtTarget: TextView
    private lateinit var btnAssist: Button
    private lateinit var steerIndicator: SteerIndicatorView
    private lateinit var steerHint: TextView
    private lateinit var controlButtons: List<View>

    // Steering inputs, combined every frame (-1 = left .. +1 = right).
    private var touchSteer = 0.0
    private var keyLeft = false
    private var keyRight = false
    private var stickSteer = 0.0

    private lateinit var displayManager: DisplayManager
    private var presentation: GlassesPresentation? = null
    private var lastFrameNanos = 0L
    private var lastStateLogNanos = 0L
    private var looping = false
    private var safetyAcknowledged = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        hideSystemBars()

        glView = findViewById<CourseGLView>(R.id.glView).also { it.attach(holder) }
        phoneHud = HudBinder(findViewById(R.id.hud))
        glassesActive = findViewById(R.id.glassesActive)
        btnStartPause = findViewById(R.id.btnStartPause)
        btnCourse = findViewById(R.id.btnCourse)
        txtTarget = findViewById(R.id.txtTargetSpeed)
        btnAssist = findViewById(R.id.btnAssist)
        steerIndicator = findViewById(R.id.steerIndicator)
        steerHint = findViewById(R.id.steerHint)

        btnStartPause.setOnClickListener { session.toggleStartPause(); refreshControls(); logState("button START/PAUSE") }
        findViewById<Button>(R.id.btnReset).setOnClickListener { session.reset(); refreshControls(); logState("button RESET") }
        findViewById<Button>(R.id.btnSpeedDown).setOnClickListener { session.adjustSpeed(-SPEED_STEP); refreshControls(); logState("button SPEED-") }
        findViewById<Button>(R.id.btnSpeedUp).setOnClickListener { session.adjustSpeed(SPEED_STEP); refreshControls(); logState("button SPEED+") }
        btnCourse.setOnClickListener { session.selectLevel(session.course.level.next()); refreshControls(); logState("button COURSE") }
        btnAssist.setOnClickListener { session.autoSteer = !session.autoSteer; refreshControls(); logState("button AUTO STEER") }
        session.onGatePassed = { g, cleared -> logState("gate ${g.index + 1} ${g.color} ${if (cleared) "CLEARED" else "MISSED"}") }
        controlButtons = listOf(btnStartPause, findViewById(R.id.btnReset), findViewById(R.id.btnSpeedDown),
            findViewById(R.id.btnSpeedUp), btnCourse, btnAssist)
        findViewById<View>(R.id.courseArea).setOnTouchListener(steerTouchListener)

        displayManager = getSystemService(DisplayManager::class.java)
        safetyAcknowledged = savedInstanceState?.getBoolean(KEY_SAFETY_ACK) ?: false
        refreshControls()
        if (!safetyAcknowledged) showSafetyNotice()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SAFETY_ACK, safetyAcknowledged)
    }

    override fun onResume() {
        super.onResume()
        displayManager.registerDisplayListener(displayListener, null)
        updatePresentation()
        glView.onResume()
        lastFrameNanos = 0L
        looping = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        // Never keep a run going in the background.
        session.pause()
        touchSteer = 0.0; keyLeft = false; keyRight = false; stickSteer = 0.0
        looping = false
        Choreographer.getInstance().removeFrameCallback(this)
        glView.onPause()
        displayManager.unregisterDisplayListener(displayListener)
        dismissPresentation()
        refreshControls()
        super.onPause()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!looping) return
        val dt = if (lastFrameNanos == 0L) 0.0 else (frameTimeNanos - lastFrameNanos) / 1e9
        lastFrameNanos = frameTimeNanos
        val before = session.status
        session.steer = currentSteer()
        session.update(dt)
        val snap = session.snapshot()
        holder.set(snap)
        phoneHud.bind(snap)
        presentation?.hud?.bind(snap)
        steerIndicator.steer = (if (session.autoSteer) snap.lateralVelocityMps / session.maxLateralMps() else session.steer).toFloat()
        if (snap.status != before) { refreshControls(); logState("status ${before.label} -> ${snap.status.label}") }
        if (frameTimeNanos - lastStateLogNanos > 1_000_000_000L) { lastStateLogNanos = frameTimeNanos; logState("tick") }
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ---- Controls -------------------------------------------------------------------------

    /** One-line state log for testing on device: adb logcat -s SkiGateHud */
    private fun logState(event: String) {
        val s = session
        Log.i(TAG, String.format(java.util.Locale.US,
            "%s | status=%s time=%.1f speed=%.0f target=%.0f steer=%.2f x=%.2f cleared=%d missed=%d/%d course=%s auto=%b display=%s",
            event, s.status.label, s.elapsedSeconds, s.motion.speedKmh, s.motion.targetKmh, s.steer, s.lateralM,
            s.gatesCleared, s.gatesMissed, s.course.gates.size, s.course.level.name, s.autoSteer,
            if (presentation != null) "GLASSES" else "PHONE"))
    }

    private fun refreshControls() {
        btnStartPause.setText(when (session.status) {
            RunStatus.RUNNING -> R.string.pause
            RunStatus.PAUSED -> R.string.resume
            RunStatus.FINISHED -> R.string.restart
            RunStatus.READY -> R.string.start
        })
        btnCourse.text = session.course.level.displayName.uppercase()
        btnCourse.isEnabled = session.status != RunStatus.RUNNING
        txtTarget.text = getString(R.string.kmh).let { "${session.motion.targetKmh.roundToInt()} $it" }
        btnAssist.setText(if (session.autoSteer) R.string.assist_on else R.string.assist_off)
        steerHint.alpha = if (session.autoSteer) 0.35f else 1f
        controlButtons.forEach { if (it !== btnCourse) it.isEnabled = safetyAcknowledged }
        if (!safetyAcknowledged) btnCourse.isEnabled = false
        holder.set(session.snapshot())
    }

    // ---- Steering --------------------------------------------------------------------------

    /** Touch steering: hold and slide anywhere on the course area; distance from centre = steering lock. */
    private val steerTouchListener = View.OnTouchListener { v, e ->
        if (!safetyAcknowledged) return@OnTouchListener false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                touchSteer = ((e.x - v.width / 2f) / (v.width * TOUCH_FULL_LOCK_FRACTION)).toDouble().coerceIn(-1.0, 1.0)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { touchSteer = 0.0; v.performClick() }
        }
        true
    }

    private fun currentSteer(): Double {
        val keys = (if (keyRight) 1.0 else 0.0) - (if (keyLeft) 1.0 else 0.0)
        return when {
            touchSteer != 0.0 -> touchSteer
            keys != 0.0 -> keys
            else -> stickSteer
        }
    }

    /** Gamepad left stick or hat steers. */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (safetyAcknowledged && event.isFromSource(InputDevice.SOURCE_JOYSTICK) && event.action == MotionEvent.ACTION_MOVE) {
            val x = event.getAxisValue(MotionEvent.AXIS_X).takeIf { kotlin.math.abs(it) > 0.15f }
                ?: event.getAxisValue(MotionEvent.AXIS_HAT_X)
            stickSteer = x.toDouble().coerceIn(-1.0, 1.0)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> keyLeft = false
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> keyRight = false
            else -> return super.onKeyUp(keyCode, event)
        }
        return true
    }

    /** Keyboard / gamepad / Bluetooth remote support for hands-off stationary testing. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!safetyAcknowledged) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> { keyLeft = true; return true }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> { keyRight = true; return true }
            KeyEvent.KEYCODE_S -> session.autoSteer = !session.autoSteer
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> session.toggleStartPause()
            KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_BUTTON_B -> session.reset()
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> session.adjustSpeed(SPEED_STEP)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MINUS -> session.adjustSpeed(-SPEED_STEP)
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_BUTTON_Y -> session.selectLevel(session.course.level.next())
            else -> return super.onKeyDown(keyCode, event)
        }
        refreshControls()
        logState("key ${KeyEvent.keyCodeToString(keyCode)}")
        return true
    }

    private fun showSafetyNotice() {
        AlertDialog.Builder(this)
            .setTitle(R.string.safety_title)
            .setMessage(R.string.safety_body)
            .setCancelable(false)
            .setPositiveButton(R.string.safety_ack) { _, _ ->
                safetyAcknowledged = true
                refreshControls()
            }
            .show()
    }

    // ---- External display (glasses) ------------------------------------------------------

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = updatePresentation()
        override fun onDisplayRemoved(displayId: Int) = updatePresentation()
        override fun onDisplayChanged(displayId: Int) = updatePresentation()
    }

    private fun presentationDisplay(): Display? =
        displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .firstOrNull { it.displayId != Display.DEFAULT_DISPLAY && it.isValid }

    private fun updatePresentation() {
        val target = presentationDisplay()
        val current = presentation
        if (current != null && current.display.displayId == target?.displayId) return
        dismissPresentation()
        if (target != null) {
            try {
                presentation = GlassesPresentation(this, target, holder).apply {
                    setOnDismissListener { if (presentation === this) { presentation = null; showPhoneCourse(true) } }
                    show()
                }
                Log.i(TAG, "Rendering course on external display ${target.displayId} (${target.name})")
                showPhoneCourse(false)
            } catch (e: WindowManager.InvalidDisplayException) {
                Log.w(TAG, "Could not show presentation on ${target.name}", e)
                presentation = null
                showPhoneCourse(true)
            }
        } else {
            showPhoneCourse(true)
        }
    }

    private fun dismissPresentation() {
        presentation?.let { presentation = null; it.dismiss() }
    }

    /** With glasses attached as a separate display, the phone shows only controls + HUD numbers. */
    private fun showPhoneCourse(show: Boolean) {
        glView.visibility = if (show) View.VISIBLE else View.INVISIBLE
        glassesActive.visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
    }

    companion object {
        private const val TAG = "SkiGateHud"
        private const val SPEED_STEP = 5.0
        private const val KEY_SAFETY_ACK = "safety_ack"
        /** Fraction of the view width from centre that gives full steering lock. */
        private const val TOUCH_FULL_LOCK_FRACTION = 0.35f
    }
}
