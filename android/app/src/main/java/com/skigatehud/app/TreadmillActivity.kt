package com.skigatehud.app

import android.app.AlertDialog
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.ui.SectionActivity
import com.skigatehud.app.ui.Style
import com.skigatehud.core.HudFormat
import com.skigatehud.core.TreadmillSession
import com.skigatehud.core.TreadmillSettings
import com.skigatehud.core.TreadmillStatus
import java.util.Locale

/**
 * Home screen: treadmill gates. Virtual red and blue gates come towards a fixed viewpoint at the
 * rhythm set here. Nothing is tracked or judged: gates simply pass at their time.
 *
 * The set runs on the UI thread, driven by Choreographer at display rate; each frame publishes an
 * immutable snapshot that the GL threads (phone preview and glasses presentation) render. When the
 * glasses are a separate presentation display the gates go there and this screen is the controller.
 */
class TreadmillActivity : SectionActivity(), Choreographer.FrameCallback {
    override val section = Section.HOME

    private lateinit var session: TreadmillSession
    private lateinit var holder: SnapshotHolder

    private lateinit var sceneView: View
    private lateinit var viewArea: FrameLayout
    private lateinit var controlsPane: View
    private var fullScreen = false
    private lateinit var phoneHud: HudBinder
    private lateinit var glassesActive: TextView
    private lateinit var btnStartPause: Button
    private lateinit var btnStop: Button
    private lateinit var rhythmValue: TextView
    private lateinit var rhythmNote: TextView
    private lateinit var gatesValue: TextView
    private lateinit var countInValue: TextView
    private lateinit var btnOffset: Button
    private lateinit var btnRhythmType: Button
    private lateinit var summary: TextView
    private lateinit var settingButtons: List<View>

    private lateinit var displayManager: DisplayManager
    private var presentation: GlassesPresentation? = null
    private var tone: ToneGenerator? = null
    internal val clack = GateClackPlayer()
    private var lastFrameNanos = 0L
    private var lastStateLogNanos = 0L
    private var looping = false
    private var safetyAcknowledged = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState) // loads AppPrefs
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        session = TreadmillSession(AppPrefs.treadmill)
        holder = SnapshotHolder(session.snapshot())
        session.onGatePassed = { g ->
            if (AppPrefs.beep) clack.play(if (g.centerX < 0) -1 else 1)
            logState("gate ${g.index + 1} ${g.color}")
        }
        session.onCountdownTick = { left -> beep(if (left == 0) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, if (left == 0) 250 else 120) }
        session.onFinished = { logState("finished") }

        setSectionContent(buildContent())
        displayManager = getSystemService(DisplayManager::class.java)
        safetyAcknowledged = savedInstanceState?.getBoolean(KEY_SAFETY_ACK) ?: false
        refreshControls()
        if (!safetyAcknowledged) showSafetyNotice()
    }

    private fun buildContent(): View {
        val ctx = this
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, top) }

        // Left: the view (same scene and HUD as the glasses).
        val method = AppPrefs.glassesMethod
        val transparent = SceneViews.isTransparent(method)
        sceneView = SceneViews.create(this, method, holder).apply { id = R.id.tmGlView }
        val hud = LayoutInflater.from(this).inflate(R.layout.view_hud, null).apply { id = R.id.tmHud }
        phoneHud = HudBinder(hud)
        glassesActive = Style.text(this, getString(R.string.glasses_active), 18f, Style.TEXT, Style.CONDENSED).apply {
            id = R.id.tmGlassesActive; gravity = Gravity.CENTER; visibility = View.GONE
        }
        viewArea = FrameLayout(this).apply {
            setBackgroundColor(if (transparent) android.graphics.Color.TRANSPARENT else android.graphics.Color.BLACK)
            addView(sceneView, FrameLayout.LayoutParams(-1, -1))
            addView(glassesActive, FrameLayout.LayoutParams(-1, -1))
            addView(hud, FrameLayout.LayoutParams(-1, -1))
            // In full screen, a tap anywhere on the view brings the controls back.
            setOnClickListener { if (fullScreen) setFullScreen(false) }
        }

        // Right: controls.
        fun stepper(down: Int, value: Int, up: Int, onDown: () -> Unit, onUp: () -> Unit): Pair<LinearLayout, TextView> {
            val v = Style.text(ctx, "", 22f, Style.TEXT, Style.CONDENSED).apply { id = value; gravity = Gravity.CENTER }
            val row = Style.hbox(ctx).apply {
                addView(Style.button(ctx, "−", null, Style.Kind.SECONDARY, 50) { onDown() }.apply { id = down }, LinearLayout.LayoutParams(Style.dp(ctx, 56), -2))
                addView(v, LinearLayout.LayoutParams(0, -2, 1f))
                addView(Style.button(ctx, "+", null, Style.Kind.SECONDARY, 50) { onUp() }.apply { id = up }, LinearLayout.LayoutParams(Style.dp(ctx, 56), -2))
            }
            return row to v
        }
        btnStartPause = Style.button(this, "", R.drawable.ic_play, Style.Kind.PRIMARY, 64) { session.toggle(); refreshControls(); logState("button START/PAUSE") }
            .apply { id = R.id.tmStartPause }
        btnStop = Style.button(this, "Stop", R.drawable.ic_stop, Style.Kind.SECONDARY, 64) { session.stop(); refreshControls(); logState("button STOP") }
            .apply { id = R.id.tmStop }
        val (rhythmRow, rv) = stepper(R.id.tmRhythmDown, R.id.tmRhythmValue, R.id.tmRhythmUp, { changeInterval(-1) }, { changeInterval(1) })
        rhythmValue = rv
        rhythmNote = Style.text(this, "", 12.5f, Style.DIM)
        val (gatesRow, gv) = stepper(R.id.tmGatesDown, R.id.tmGatesValue, R.id.tmGatesUp,
            { change { it.copy(gateCount = it.gateCount - if (it.gateCount > 20) 10 else 5) } },
            { change { it.copy(gateCount = it.gateCount + if (it.gateCount >= 20) 10 else 5) } })
        gatesValue = gv
        val (countRow, cv) = stepper(R.id.tmCountInDown, R.id.tmCountInValue, R.id.tmCountInUp,
            { change { it.copy(countInSeconds = it.countInSeconds - 1) } }, { change { it.copy(countInSeconds = it.countInSeconds + 1) } })
        countInValue = cv
        btnOffset = Style.button(this, "", null, Style.Kind.SECONDARY, 50) { change { it.copy(offset = it.offset.next()) } }.apply { id = R.id.tmOffset }
        btnRhythmType = Style.button(this, "", null, Style.Kind.SECONDARY, 50) { change { it.copy(rhythm = it.rhythm.next()) } }.apply { id = R.id.tmRhythmType }
        summary = Style.text(this, "", 13f, Style.DIM).apply { id = R.id.tmSummary }
        settingButtons = listOf(rhythmRow.getChildAt(0), rhythmRow.getChildAt(2), gatesRow.getChildAt(0), gatesRow.getChildAt(2),
            countRow.getChildAt(0), countRow.getChildAt(2), btnOffset, btnRhythmType)

        val controls = Style.vbox(this).apply {
            val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
            addView(Style.title(ctx, "Treadmill gates"))
            addView(Style.hbox(ctx).apply {
                addView(btnStartPause, LinearLayout.LayoutParams(0, -2, 1.4f))
                addView(btnStop, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 8) })
            }, lp(10))
            addView(Style.caption(ctx, "Time between gates"), lp(14)); addView(rhythmRow, lp(4)); addView(rhythmNote, lp(4))
            addView(Style.caption(ctx, "Gate offset"), lp(12)); addView(btnOffset, lp(4))
            addView(Style.caption(ctx, "Rhythm"), lp(12)); addView(btnRhythmType, lp(4))
            addView(Style.caption(ctx, "Gates in the set"), lp(12)); addView(gatesRow, lp(4))
            addView(Style.caption(ctx, "Count-in (seconds)"), lp(12)); addView(countRow, lp(4))
            addView(summary, lp(12))
            addView(Style.button(ctx, "See-through test (belt stopped)", R.drawable.ic_glasses, Style.Kind.QUIET, 50) {
                startActivity(android.content.Intent(ctx, com.skigatehud.app.glasses.SeeThroughTestActivity::class.java))
            }.apply { id = R.id.tmSeeThrough }, lp(12))
            addView(Style.button(ctx, "Full screen (mirror mode)", R.drawable.ic_fullscreen, Style.Kind.QUIET, 50) { setFullScreen(true) }
                .apply { id = R.id.tmFullScreen }, lp(8))
            addView(Style.text(ctx, "Keys: Space/Enter/A start–pause · R/B stop · ↑↓ rhythm", 12f, Style.FAINT), lp(8))
        }
        controlsPane = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(controls) }
        return Style.hbox(this).apply {
            gravity = Gravity.TOP
            if (transparent) setBackgroundColor(android.graphics.Color.TRANSPARENT)
            addView(viewArea, LinearLayout.LayoutParams(0, -1, 1f))
            addView(controlsPane, LinearLayout.LayoutParams(Style.dp(ctx, 300), -1))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SAFETY_ACK, safetyAcknowledged)
    }

    override fun onResume() {
        super.onResume()
        if (tone == null) tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull()
        displayManager.registerDisplayListener(displayListener, null)
        updatePresentation()
        if (SceneViews.isTransparent(AppPrefs.glassesMethod)) {
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            (findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        SceneViews.resume(sceneView)
        lastFrameNanos = 0L
        looping = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        // Never keep a set going in the background.
        session.pause()
        looping = false
        Choreographer.getInstance().removeFrameCallback(this)
        SceneViews.pause(sceneView)
        displayManager.unregisterDisplayListener(displayListener)
        dismissPresentation()
        tone?.release(); tone = null
        clack.release()
        refreshControls()
        super.onPause()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!looping) return
        val dt = if (lastFrameNanos == 0L) 0.0 else (frameTimeNanos - lastFrameNanos) / 1e9
        lastFrameNanos = frameTimeNanos
        val before = session.status
        session.update(dt)
        val snap = session.snapshot()
        holder.set(snap)
        phoneHud.bind(snap)
        presentation?.hud?.bind(snap)
        SceneViews.frame(sceneView); SceneViews.frame(presentation?.sceneView)
        if (snap.status != before) { refreshControls(); logState("status ${before.label} -> ${snap.status.label}") }
        if (frameTimeNanos - lastStateLogNanos > 1_000_000_000L) { lastStateLogNanos = frameTimeNanos; logState("tick"); publishStatus() }
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ---- Settings ---------------------------------------------------------------------------

    private val editable get() = session.status == TreadmillStatus.READY || session.status == TreadmillStatus.FINISHED

    private fun change(f: (TreadmillSettings) -> TreadmillSettings) {
        if (!editable) return
        val s = f(session.settings).clamped()
        if (session.applySettings(s)) AppPrefs.setTreadmill(this, s)
        refreshControls()
        logState("settings")
    }

    private fun changeInterval(steps: Int) = change {
        it.copy(secondsBetweenGates = it.secondsBetweenGates + steps * TreadmillSettings.INTERVAL_STEP_S)
    }

    private fun refreshControls() {
        val st = session.status
        val s = session.settings
        btnStartPause.text = when (st) {
            TreadmillStatus.RUNNING, TreadmillStatus.COUNTDOWN -> getString(R.string.pause)
            TreadmillStatus.PAUSED -> getString(R.string.resume)
            TreadmillStatus.FINISHED -> getString(R.string.restart)
            TreadmillStatus.READY -> getString(R.string.start)
        }.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
        Style.setButtonIcon(btnStartPause, if (st == TreadmillStatus.RUNNING || st == TreadmillStatus.COUNTDOWN) R.drawable.ic_pause else R.drawable.ic_play, android.graphics.Color.WHITE)
        rhythmValue.text = HudFormat.interval(s.secondsBetweenGates)
        rhythmNote.text = String.format(Locale.US, "Virtual gates %.0f m apart, so they approach at ≈ %.0f km/h. Set by the rhythm; not your belt speed.",
            com.skigatehud.core.TreadmillCourse.SPACING_M, s.approachKmh)
        gatesValue.text = s.gateCount.toString()
        countInValue.text = "${s.countInSeconds} s"
        btnOffset.text = "${s.offset.label} (±${String.format(Locale.US, "%.1f", s.offset.offsetM)} m)"
        btnRhythmType.text = s.rhythm.label
        summary.text = String.format(Locale.US, "Set length ≈ %s (planned, from the settings). Gates alternate red left, blue right. Nothing is tracked or scored.",
            HudFormat.time(s.durationSeconds).substringBefore('.'))
        btnStartPause.isEnabled = safetyAcknowledged
        btnStop.isEnabled = safetyAcknowledged && st != TreadmillStatus.READY
        settingButtons.forEach { it.isEnabled = safetyAcknowledged && editable }
        holder.set(session.snapshot())
        phoneHud.bind(session.snapshot())
    }

    /** Leaving through the bar stops the set. */
    override fun beforeLeave(proceed: () -> Unit) { session.stop(); refreshControls(); proceed() }

    private fun beep(type: Int, ms: Int) { if (AppPrefs.beep) runCatching { tone?.startTone(type, ms) } }

    /** One-line state log for testing on device: adb logcat -s SkiGateHud */
    private fun logState(event: String) {
        val s = session
        Log.i(TAG, String.format(Locale.US, "%s | status=%s time=%.1f gates=%d/%d interval=%.1f offset=%s rhythm=%s display=%s",
            event, s.status.name, s.elapsedSeconds, s.gatesPassed, s.course.gates.size, s.settings.secondsBetweenGates,
            s.settings.offset.name, s.settings.rhythm.name, if (presentation != null) "GLASSES" else "PHONE"))
    }

    // ---- Keys: keyboard, gamepad or a Bluetooth remote, so a helper can run the set. ----------

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!safetyAcknowledged) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> session.toggle()
            KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_MEDIA_STOP -> session.stop()
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> changeInterval(1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MINUS -> changeInterval(-1)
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
            .setPositiveButton(R.string.safety_ack) { _, _ -> safetyAcknowledged = true; refreshControls() }
            .show()
    }

    // ---- External display (glasses) --------------------------------------------------------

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
                    setOnDismissListener { if (presentation === this) { presentation = null; showPhoneView(true) } }
                    show()
                }
                Log.i(TAG, "Rendering gates on external display ${target.displayId} (${target.name})")
                showPhoneView(false)
            } catch (e: WindowManager.InvalidDisplayException) {
                Log.w(TAG, "Could not show presentation on ${target.name}", e)
                presentation = null
                showPhoneView(true)
            }
        } else {
            showPhoneView(true)
        }
    }

    private fun dismissPresentation() {
        presentation?.let { presentation = null; it.dismiss() }
    }

    /** With the glasses as a separate display, the phone shows only the controls and HUD numbers. */
    private fun showPhoneView(show: Boolean) {
        sceneView.visibility = if (show) View.VISIBLE else View.INVISIBLE
        glassesActive.visibility = if (show) View.GONE else View.VISIBLE
    }

    /**
     * Mirror mode (the glasses show this whole screen): hide the controls and the bar so only the
     * black view and its HUD remain; the grey panels would glow in the glasses. Keys still work.
     */
    fun setFullScreen(on: Boolean) {
        fullScreen = on
        controlsPane.visibility = if (on) View.GONE else View.VISIBLE
        setChromeVisible(!on)
        viewArea.isClickable = on
        logState(if (on) "full screen" else "controls shown")
    }

    private fun publishStatus() {
        com.skigatehud.app.glasses.ArStatus.last = com.skigatehud.app.glasses.ArStatus.Snapshot(
            updatedMs = System.currentTimeMillis(),
            status = session.status.name,
            outputDisplay = presentation?.display?.let { "${it.name} (id ${it.displayId})" },
            fullScreen = fullScreen,
            phoneFrames = SceneViews.frames(sceneView) ?: 0L,
            glassesFrames = presentation?.let { SceneViews.frames(it.sceneView) },
            method = AppPrefs.glassesMethod.label,
        )
    }

    /** For tests. */
    internal val sessionForTest get() = session
    internal val presentationForTest get() = presentation

    companion object {
        private const val TAG = "SkiGateHud"
        private const val KEY_SAFETY_ACK = "safety_ack"
    }
}
