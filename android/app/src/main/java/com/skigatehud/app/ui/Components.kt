package com.skigatehud.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.skigatehud.app.R

/**
 * Reusable v6 components built on [Style]. All plain views: no animations beyond a short
 * rotate of the chevron, so they cost nothing on the Beam Pro while a GL scene is running.
 */

/** A card whose body opens and closes under a tappable header ("Advanced Options"). */
class Expandable(ctx: Context, title: String, subtitle: String? = null, expanded: Boolean = false, headerId: Int = View.NO_ID) {
    val view: LinearLayout = Style.card(ctx, 0)
    val body: LinearLayout = Style.vbox(ctx).apply {
        val p = Style.dp(ctx, 14); setPadding(p, 0, p, p)
    }
    private val chevron = ImageView(ctx).apply { setImageResource(R.drawable.ic_expand); setColorFilter(Style.DIM) }
    val header: LinearLayout = Style.hbox(ctx).apply {
        if (headerId != View.NO_ID) id = headerId
        val p = Style.dp(ctx, 14); setPadding(p, p, p, p)
        minimumHeight = Style.dp(ctx, 52)
        isClickable = true; isFocusable = true
        contentDescription = title
        addView(Style.vbox(ctx).apply {
            addView(Style.text(ctx, title, 17f, Style.TEXT, Style.CONDENSED))
            if (subtitle != null) addView(Style.text(ctx, subtitle, 13f, Style.DIM).apply { setPadding(0, Style.dp(ctx, 3), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(chevron, LinearLayout.LayoutParams(Style.dp(ctx, 24), Style.dp(ctx, 24)))
        setOnClickListener { toggle() }
    }
    var expanded = expanded
        private set

    init {
        view.addView(header, LinearLayout.LayoutParams(-1, -2))
        view.addView(body, LinearLayout.LayoutParams(-1, -2))
        apply(false)
    }

    fun toggle() { expanded = !expanded; apply(true) }
    fun setExpanded(on: Boolean) { if (on != expanded) toggle() }

    private fun apply(animate: Boolean) {
        body.visibility = if (expanded) View.VISIBLE else View.GONE
        val target = if (expanded) 180f else 0f
        if (animate) chevron.animate().rotation(target).setDuration(150).start() else chevron.rotation = target
    }
}

/**
 * A labelled slider: caption and current value above a blue track. Works in whole steps between
 * [min] and [max]; [format] turns a value into the label, [onChange] fires on user moves only.
 */
class LabeledSlider(
    ctx: Context, caption: String, val min: Double, val max: Double, val step: Double,
    private val format: (Double) -> String, private val onChange: (Double) -> Unit,
) {
    val label: TextView = Style.text(ctx, caption, 15f, Style.DIM, Style.MEDIUM)
    val valueText: TextView = Style.text(ctx, "", 17f, Style.TEXT, Style.CONDENSED)
    val note: TextView = Style.text(ctx, "", 12.5f, Style.DIM).apply { visibility = View.GONE }
    val seek: SeekBar = SeekBar(ctx).apply {
        max = ((this@LabeledSlider.max - min) / step).toInt().coerceAtLeast(1)
        progressTintList = ColorStateList.valueOf(Style.BLUE)
        progressBackgroundTintList = ColorStateList.valueOf(Style.STROKE)
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
        contentDescription = caption
        minimumHeight = Style.dp(ctx, 36)
        val p = Style.dp(ctx, 10); setPadding(p, 0, p, 0)
    }
    val view: LinearLayout = Style.vbox(ctx).apply {
        addView(Style.hbox(ctx).apply {
            addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            addView(valueText)
        })
        addView(seek, LinearLayout.LayoutParams(-1, Style.dp(ctx, 40)).apply { topMargin = Style.dp(ctx, 2) })
        addView(note)
    }
    private var updating = false

    init {
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                val v = valueAt(p)
                valueText.text = format(v)
                if (fromUser && !updating) onChange(v)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
    }

    fun valueAt(p: Int) = (min + p * step).coerceIn(min, max)

    /** Shows [v] without calling back; [label] overrides the formatted text (e.g. "Full line"). */
    fun set(v: Double, label: String? = null) {
        updating = true
        seek.progress = ((v.coerceIn(min, max) - min) / step + 0.5).toInt()
        updating = false
        valueText.text = label ?: format(v)
    }

    fun setNote(s: String?) { note.text = s ?: ""; note.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE }

    fun setEnabled(on: Boolean) { seek.isEnabled = on; view.alpha = if (on) 1f else 0.5f }
}

/** A row of mutually exclusive options in one rounded track; the selected one is filled blue. */
class Segmented(ctx: Context, labels: List<String>, private val onSelect: (Int) -> Unit) {
    val items: List<TextView> = labels.mapIndexed { i, l ->
        Style.text(ctx, l, 14f, Style.DIM, Style.MEDIUM).apply {
            gravity = Gravity.CENTER; val p = Style.dp(ctx, 8); setPadding(p / 2, p, p / 2, p)
            minHeight = Style.dp(ctx, 40); isClickable = true; isFocusable = true
            setOnClickListener { select(i); onSelect(i) }
        }
    }
    val view: LinearLayout = Style.hbox(ctx).apply {
        background = Style.rounded(Style.SURFACE2, 14f, ctx)
        val p = Style.dp(ctx, 3); setPadding(p, p, p, p)
        items.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }
    var selected = -1
        private set

    fun select(i: Int) {
        selected = i
        items.forEachIndexed { j, t ->
            val on = j == i
            t.setTextColor(if (on) Color.WHITE else Style.DIM)
            t.background = if (on) Style.rounded(Style.BLUE, 11f, t.context) else null
        }
    }
}

/** Small "pill" label: SIMULATED, LOW GPS, MEASURED, ESTIMATE… */
fun Style.pill(ctx: Context, s: String, color: Int): TextView = text(ctx, s, 12f, color, CONDENSED).apply {
    letterSpacing = 0.06f
    val h = dp(ctx, 8); val v = dp(ctx, 4); setPadding(h, v, h, v)
    background = rounded(alpha(color, 40), 10f, ctx, alpha(color, 120))
}

/** Compact stat: small caption over a bold value, for rows inside cards. */
fun Style.stat(ctx: Context, caption: String, value: String, valueColor: Int = TEXT, valueSp: Float = 19f): LinearLayout = vbox(ctx).apply {
    addView(caption(ctx, caption))
    addView(text(ctx, value, valueSp, if (value == "--") FAINT else valueColor, CONDENSED).apply { setPadding(0, dp(ctx, 4), 0, 0) })
}

/** A round icon button for map controls (zoom, rotate…), at least 48 dp. */
fun Style.iconButton(ctx: Context, icon: Int, description: String, sizeDp: Int = 48, onClick: () -> Unit): ImageView = ImageView(ctx).apply {
    setImageResource(icon); setColorFilter(TEXT)
    val p = dp(ctx, 12); setPadding(p, p, p, p)
    background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)),
        rounded(alpha(SURFACE, 225), sizeDp / 2f, ctx, alpha(STROKE, 200)), null)
    contentDescription = description; isClickable = true; isFocusable = true
    layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
    setOnClickListener { onClick() }
}
