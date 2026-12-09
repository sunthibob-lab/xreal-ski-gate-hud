package com.skigatehud.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.skigatehud.core.gps.GpsLevel

/**
 * The v3 design system: one dark palette, one type scale, a few components. Everything is
 * built in code so the screens stay consistent and need no XML layouts.
 *
 * One race palette, used the same way everywhere:
 *  red and blue = the gate colours (and red also "unavailable"), green = working / measured,
 *  amber = limited accuracy or an estimate (its only use), greys for everything else.
 */
object Style {
    val BG = Color.parseColor("#0B0E11")
    val SURFACE = Color.parseColor("#161B21")
    val SURFACE2 = Color.parseColor("#1F262E")
    val STROKE = Color.parseColor("#2A333C")
    val TEXT = Color.parseColor("#F4F6F8")
    val DIM = Color.parseColor("#9AA5AF")
    val FAINT = Color.parseColor("#5D6872")
    val GREEN = Color.parseColor("#2FD38A")
    /** Amber: "limited" / "estimate" only. */
    val YELLOW = Color.parseColor("#FFB020")
    val RED = Color.parseColor("#FF3B30")
    val BLUE = Color.parseColor("#2F7BFF")
    val GATE_RED = RED
    val GATE_BLUE = BLUE
    /** Selected-tab accents, alternating like gates down the rail. */
    val ACCENT_FOR = intArrayOf(GATE_RED, GATE_BLUE)

    /** Status of a value or a sensor. */
    enum class Level(val color: Int) { OK(GREEN), LIMITED(YELLOW), NONE(RED), NEUTRAL(DIM) }

    fun level(gps: GpsLevel): Level = when (gps) {
        GpsLevel.GOOD -> Level.OK
        GpsLevel.FAIR -> Level.LIMITED
        else -> Level.NONE
    }

    /** Plain words for the GPS state, for people who don't know what "fix" means. */
    fun gpsWords(gps: GpsLevel): String = when (gps) {
        GpsLevel.GOOD -> "GPS good"
        GpsLevel.FAIR -> "GPS limited accuracy"
        GpsLevel.INSUFFICIENT -> "GPS too inaccurate"
        GpsLevel.STALE -> "GPS signal lost"
        GpsLevel.NO_FIX -> "Searching for GPS…"
        GpsLevel.NO_RECEIVER -> "No GPS receiver"
    }

    fun dp(ctx: Context, v: Number): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    val CONDENSED: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun rounded(color: Int, radiusDp: Float, ctx: Context, strokeColor: Int? = null, strokeDp: Float = 1f) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(ctx, radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(ctx, strokeDp), strokeColor)
    }

    // ---- text ----

    fun text(ctx: Context, s: CharSequence = "", sp: Float = 16f, color: Int = TEXT, face: Typeface = Typeface.DEFAULT): TextView =
        TextView(ctx).apply { text = s; textSize = sp; setTextColor(color); typeface = face; includeFontPadding = false }

    fun title(ctx: Context, s: CharSequence) = text(ctx, s, 26f, TEXT, CONDENSED).apply { letterSpacing = 0.02f }

    /** Small upper-case caption above a value. */
    fun caption(ctx: Context, s: CharSequence, color: Int = DIM) = text(ctx, s.toString().uppercase(), 12f, color, CONDENSED).apply { letterSpacing = 0.12f }

    /** Big number (speed, time…). */
    fun number(ctx: Context, sp: Float, color: Int = TEXT) = text(ctx, "--", sp, color, CONDENSED)

    // ---- containers ----

    fun card(ctx: Context, padDp: Int = 14, color: Int = SURFACE): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(color, 16f, ctx, STROKE)
        val p = dp(ctx, padDp); setPadding(p, p, p, p)
    }

    fun vbox(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun hbox(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun weighted(w: Float = 1f, marginDp: Int = 0, ctx: Context? = null, height: Int = LinearLayout.LayoutParams.MATCH_PARENT) =
        LinearLayout.LayoutParams(0, height, w).apply {
            if (ctx != null) { marginStart = dp(ctx, marginDp); marginEnd = dp(ctx, marginDp) }
        }

    fun spacer(ctx: Context, dp: Int) = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(ctx, dp), dp(ctx, dp)) }

    // ---- chips ----

    /** Rounded status chip with a coloured dot. */
    fun chip(ctx: Context): TextView = text(ctx, "", 14f, TEXT, MEDIUM).apply {
        val h = dp(ctx, 12); val v = dp(ctx, 6); setPadding(h, v, h, v)
        gravity = Gravity.CENTER_VERTICAL
    }

    fun setChip(tv: TextView, s: CharSequence, level: Level) {
        tv.text = "●  $s"
        tv.setTextColor(level.color)
        tv.background = rounded(Color.argb(38, Color.red(level.color), Color.green(level.color), Color.blue(level.color)), 18f, tv.context,
            Color.argb(110, Color.red(level.color), Color.green(level.color), Color.blue(level.color)))
    }

    // ---- buttons ----

    enum class Kind { PRIMARY, SECONDARY, DANGER, QUIET }

    /** Large touch target (≥ 56 dp) with an optional icon; readable with gloves and in sunlight. */
    fun button(ctx: Context, label: CharSequence, icon: Int? = null, kind: Kind = Kind.SECONDARY, heightDp: Int = 56, onClick: (View) -> Unit): Button =
        Button(ctx).apply {
            text = label; isAllCaps = false; textSize = if (heightDp >= 64) 19f else 16f; typeface = CONDENSED
            letterSpacing = 0.03f; stateListAnimator = null
            minHeight = dp(ctx, heightDp); minimumHeight = dp(ctx, heightDp)
            val (bg, fg) = when (kind) {
                Kind.PRIMARY -> GREEN to Color.parseColor("#06140E")
                Kind.DANGER -> RED to Color.WHITE
                Kind.SECONDARY -> SURFACE2 to TEXT
                Kind.QUIET -> SURFACE to DIM
            }
            setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(FAINT, fg)))
            val normal = rounded(bg, 14f, ctx, if (kind == Kind.SECONDARY || kind == Kind.QUIET) STROKE else null)
            val disabled = rounded(SURFACE, 14f, ctx, STROKE)
            val focused = rounded(bg, 14f, ctx, TEXT, 2f)
            val states = StateListDrawable().apply {
                addState(intArrayOf(-android.R.attr.state_enabled), disabled)
                addState(intArrayOf(android.R.attr.state_focused), focused)
                addState(intArrayOf(), normal)
            }
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(70, 255, 255, 255)), states, null)
            val ph = dp(ctx, 16); setPadding(ph, 0, ph, 0)
            if (icon != null) {
                val d = ctx.getDrawable(icon)!!.mutate()
                val s = dp(ctx, if (heightDp >= 64) 26 else 22); d.setBounds(0, 0, s, s); d.setTint(fg)
                setCompoundDrawablesRelative(d, null, null, null); compoundDrawablePadding = dp(ctx, 10)
            }
            gravity = Gravity.CENTER
            setOnClickListener(onClick)
        }

    fun setButtonIcon(b: Button, icon: Int, tint: Int) {
        val d = b.context.getDrawable(icon)!!.mutate()
        val s = dp(b.context, if (b.minHeight >= dp(b.context, 64)) 26 else 22); d.setBounds(0, 0, s, s); d.setTint(tint)
        b.setCompoundDrawablesRelative(d, null, null, null)
    }
}

/**
 * A labelled value: caption, big value with unit, and a small note that says where the value
 * comes from ("measured", "≈ estimate", "no GPS"). The value colour shows its status.
 */
class Tile(ctx: Context, caption: String, valueSp: Float = 34f, id: Int = View.NO_ID) {
    val view: LinearLayout = Style.card(ctx, 12)
    val caption: TextView = Style.caption(ctx, caption)
    val value: TextView = Style.number(ctx, valueSp).apply { if (id != View.NO_ID) this.id = id }
    val unit: TextView = Style.text(ctx, "", 15f, Style.DIM, Style.CONDENSED)
    val note: TextView = Style.text(ctx, "", 12f, Style.DIM)

    init {
        view.addView(this.caption)
        view.addView(Style.hbox(ctx).apply {
            gravity = Gravity.BOTTOM
            setPadding(0, Style.dp(ctx, 6), 0, Style.dp(ctx, 4))
            addView(value); addView(unit.apply { setPadding(Style.dp(ctx, 6), 0, 0, Style.dp(ctx, 3)) })
        })
        view.addView(note)
    }

    fun set(v: String, u: String = "", n: String = "", level: Style.Level = Style.Level.NEUTRAL, valueColor: Int? = null) {
        value.text = v; unit.text = u; note.text = n
        value.setTextColor(valueColor ?: if (v == "--") Style.FAINT else Style.TEXT)
        note.setTextColor(if (level == Style.Level.NEUTRAL) Style.DIM else level.color)
    }
}
