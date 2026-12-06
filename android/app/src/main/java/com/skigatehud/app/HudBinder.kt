package com.skigatehud.app

import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import com.skigatehud.core.GateColor
import com.skigatehud.core.HudFormat
import com.skigatehud.core.RunSnapshot
import com.skigatehud.core.RunStatus

/** Updates one inflated `view_hud` layout from snapshots, touching views only on change. */
class HudBinder(root: View) {
    private val ctx = root.context
    private val time: TextView = root.findViewById(R.id.hudTime)
    private val speed: TextView = root.findViewById(R.id.hudSpeed)
    private val status: TextView = root.findViewById(R.id.hudStatus)
    private val course: TextView = root.findViewById(R.id.hudCourse)
    private val gates: TextView = root.findViewById(R.id.hudGates)
    private val missed: TextView = root.findViewById(R.id.hudMissed)
    private val swatch: View = root.findViewById(R.id.hudGateSwatch)
    private val gateColor: TextView = root.findViewById(R.id.hudGateColor)

    private var lastColor: GateColor? = GateColor.RED
    private var lastStatus: RunStatus? = null
    private var lastFlash: Int? = null
    private var lastMissedColor = 0

    fun bind(s: RunSnapshot) {
        time.setIfChanged(HudFormat.time(s.elapsedSeconds))
        speed.setIfChanged(HudFormat.speed(s.speedKmh))
        gates.setIfChanged(HudFormat.gates(s.gatesCleared, s.totalGates))
        missed.setIfChanged("${ctx.getString(R.string.missed)} ${s.gatesMissed}")
        course.setIfChanged("${s.course.level.displayName.uppercase()} · ${s.motionLabel} · ${if (s.autoSteer) "AUTO" else "MANUAL"}")

        // Brief flash on the counter: green when a gate is cleared, red when one is missed.
        val running = s.status == RunStatus.RUNNING
        val flash = when {
            running && s.elapsedSeconds - s.lastGateMissedAt < 0.6 -> FLASH_MISS
            running && s.elapsedSeconds - s.lastGatePassedAt < 0.4 -> FLASH_CLEAR
            else -> FLASH_NONE
        }
        if (flash != lastFlash) {
            gates.setTextColor(ctx.getColor(when (flash) { FLASH_CLEAR -> R.color.accent; FLASH_MISS -> R.color.gate_red; else -> R.color.hud_text }))
            lastFlash = flash
        }
        val missedColor = if (flash == FLASH_MISS) R.color.gate_red else if (s.gatesMissed > 0) R.color.warn else R.color.hud_dim
        if (missedColor != lastMissedColor) { missed.setTextColor(ctx.getColor(missedColor)); lastMissedColor = missedColor }

        if (s.status != lastStatus) {
            status.text = s.status.label
            val c = ctx.getColor(when (s.status) {
                RunStatus.RUNNING -> R.color.accent
                RunStatus.PAUSED -> R.color.warn
                RunStatus.FINISHED -> R.color.finish
                RunStatus.READY -> R.color.hud_text
            })
            status.setTextColor(c)
            lastStatus = s.status
        }

        val color = s.currentGateColor
        if (color != lastColor || gateColor.text.isEmpty()) {
            val res = when (color) {
                GateColor.RED -> R.color.gate_red
                GateColor.BLUE -> R.color.gate_blue
                GateColor.FINISH, null -> R.color.finish
            }
            val c = ctx.getColor(res)
            gateColor.text = HudFormat.gateColor(color)
            gateColor.setTextColor(c)
            swatch.backgroundTintList = ColorStateList.valueOf(c)
            lastColor = color
        }
    }

    private companion object {
        const val FLASH_NONE = 0
        const val FLASH_CLEAR = 1
        const val FLASH_MISS = 2
    }

    private fun TextView.setIfChanged(value: String) {
        if (text.toString() != value) text = value
    }
}
