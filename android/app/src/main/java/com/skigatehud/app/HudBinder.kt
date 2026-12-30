package com.skigatehud.app

import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import com.skigatehud.core.GateColor
import com.skigatehud.core.HudFormat
import com.skigatehud.core.TreadmillSnapshot
import com.skigatehud.core.TreadmillStatus

/** Updates one inflated `view_hud` layout from treadmill snapshots, touching views only on change. */
class HudBinder(root: View) {
    private val ctx = root.context
    private val time: TextView = root.findViewById(R.id.hudTime)
    private val rhythm: TextView = root.findViewById(R.id.hudSpeed)
    private val status: TextView = root.findViewById(R.id.hudStatus)
    private val info: TextView = root.findViewById(R.id.hudCourse)
    private val gates: TextView = root.findViewById(R.id.hudGates)
    private val nextIn: TextView = root.findViewById(R.id.hudMissed)
    private val countdown: TextView = root.findViewById(R.id.hudCountdown)
    private val swatch: View = root.findViewById(R.id.hudGateSwatch)
    private val gateText: TextView = root.findViewById(R.id.hudGateColor)

    private var lastColor: GateColor? = null
    private var lastStatus: TreadmillStatus? = null
    private var lastFlash: Boolean? = null

    fun bind(s: TreadmillSnapshot) {
        time.setIfChanged(HudFormat.time(s.elapsedSeconds))
        rhythm.setIfChanged(HudFormat.interval(s.settings.secondsBetweenGates))
        gates.setIfChanged(HudFormat.gates(s.gatesPassed, s.totalGates))
        info.setIfChanged("RHYTHM · ${s.settings.rhythm.label.uppercase()} · ${s.settings.offset.label.uppercase()}")
        nextIn.setIfChanged(s.secondsToNextGate?.takeIf { s.status == TreadmillStatus.RUNNING }?.let { "NEXT IN ${HudFormat.interval(it)}" } ?: "")

        val counting = s.status == TreadmillStatus.COUNTDOWN
        countdown.visibility = if (counting) View.VISIBLE else View.GONE
        if (counting) countdown.setIfChanged(HudFormat.countdown(s.countdownSeconds))

        // A short pulse on the counter when a gate reaches you (it is not a score).
        val flash = s.status == TreadmillStatus.RUNNING && s.elapsedSeconds - s.lastGateAt < 0.3
        if (flash != lastFlash) { gates.setTextColor(ctx.getColor(if (flash) R.color.accent else R.color.hud_text)); lastFlash = flash }

        if (s.status != lastStatus) {
            status.text = s.status.label
            status.setTextColor(ctx.getColor(when (s.status) {
                TreadmillStatus.RUNNING -> R.color.accent
                TreadmillStatus.PAUSED, TreadmillStatus.COUNTDOWN -> R.color.warn
                TreadmillStatus.FINISHED -> R.color.finish
                TreadmillStatus.READY -> R.color.hud_text
            }))
            lastStatus = s.status
        }

        val color = s.nextGate?.color
        gateText.setIfChanged(HudFormat.nextGate(s))
        if (color != lastColor || lastStatus == null) {
            val c = ctx.getColor(when (color) { GateColor.RED -> R.color.gate_red; GateColor.BLUE -> R.color.gate_blue; GateColor.FINISH, null -> R.color.finish })
            gateText.setTextColor(c)
            swatch.backgroundTintList = ColorStateList.valueOf(c)
            lastColor = color
        }
    }

    private fun TextView.setIfChanged(value: String) {
        if (text.toString() != value) text = value
    }
}
