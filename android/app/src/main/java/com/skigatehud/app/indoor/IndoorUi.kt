package com.skigatehud.app.indoor

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.skigatehud.app.R
import com.skigatehud.app.ui.Style
import com.skigatehud.app.ui.pill
import com.skigatehud.core.indoor.AlpineFactory
import com.skigatehud.core.indoor.TrainingProfiles
import com.skigatehud.core.indoor.TrainingSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Shared building blocks for the Alpine Factory screens: dark cards, red/blue accents, big text. */
object IndoorUi {
    val RED = Style.GATE_RED
    val BLUE = Style.GATE_BLUE

    fun date(ms: Long): String = SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault()).format(Date(ms))
    fun dateTime(ms: Long): String = SimpleDateFormat("EEE d MMM · HH:mm", Locale.getDefault()).format(Date(ms))

    fun lp(ctx: Context, top: Int = 12) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, top) }

    /**
     * Page scaffold: a back link, the mode caption, [title] and [subtitle], and the device rule.
     * Returns (scroll view to show, column to fill).
     */
    fun page(a: Activity, title: String, subtitle: String?, showRule: Boolean = true): Pair<ScrollView, LinearLayout> {
        val ctx: Context = a
        val col = Style.vbox(ctx).apply {
            val p = Style.dp(ctx, 20); setPadding(p, Style.dp(ctx, 14), p, Style.dp(ctx, 28))
        }
        val back = Style.text(ctx, "‹  Back", 16f, Style.ACCENT, Style.MEDIUM).apply {
            id = R.id.btnIndoorBack
            val p = Style.dp(ctx, 8); setPadding(0, p, Style.dp(ctx, 16), p)
            setOnClickListener { a.finish() }
        }
        col.addView(Style.hbox(ctx).apply {
            addView(back)
            addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            addView(brandMark(ctx))
        })
        col.addView(Style.title(ctx, title).apply { textSize = 30f }, lp(ctx, 4))
        if (subtitle != null) col.addView(Style.text(ctx, subtitle, 15f, Style.DIM), lp(ctx, 4))
        if (showRule) col.addView(ruleBanner(ctx), lp(ctx, 14))
        val scroll = ScrollView(ctx).apply { isFillViewport = true; addView(col) }
        return scroll to col
    }

    /** "ALPINE FACTORY TRAINING" with a red and a blue bar. */
    fun brandMark(ctx: Context): View = Style.hbox(ctx).apply {
        addView(View(ctx).apply { background = Style.rounded(RED, 2f, ctx) }, LinearLayout.LayoutParams(Style.dp(ctx, 4), Style.dp(ctx, 18)))
        addView(View(ctx).apply { background = Style.rounded(BLUE, 2f, ctx) }, LinearLayout.LayoutParams(Style.dp(ctx, 4), Style.dp(ctx, 18)).apply { marginStart = Style.dp(ctx, 3) })
        addView(Style.caption(ctx, "Alpine Factory Training", Style.TEXT), LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 8) })
    }

    /** The facility's device rule, on every screen. */
    fun ruleBanner(ctx: Context): View = Style.hbox(ctx).apply {
        id = R.id.indoorRuleBanner
        gravity = Gravity.CENTER_VERTICAL
        background = Style.rounded(Style.alpha(RED, 34), 14f, ctx, Style.alpha(RED, 120))
        val p = Style.dp(ctx, 12); setPadding(p, Style.dp(ctx, 10), p, Style.dp(ctx, 10))
        addView(Style.text(ctx, "⛔", 20f, Style.TEXT))
        addView(Style.vbox(ctx).apply {
            addView(Style.text(ctx, "Phone and glasses off the slope", 15f, Style.TEXT, Style.CONDENSED))
            addView(Style.text(ctx, AlpineFactory.DEVICE_RULE + " " + AlpineFactory.USE_BEFORE_AFTER, 13f, Style.DIM).apply { setPadding(0, Style.dp(ctx, 2), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Style.dp(ctx, 12) })
    }

    /** A dark card with a coloured accent bar on the left. */
    fun accentCard(ctx: Context, accent: Int, padDp: Int = 16): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Style.blend(Style.SURFACE, accent, 0.10f), Style.SURFACE)).apply {
            cornerRadius = Style.dp(ctx, 18).toFloat(); setStroke(Style.dp(ctx, 1), Style.alpha(Style.STROKE, 220))
        }
        background = android.graphics.drawable.LayerDrawable(arrayOf(bg, GradientDrawable().apply {
            setColor(accent); cornerRadii = FloatArray(8) { i -> if (i == 0 || i == 1 || i == 6 || i == 7) Style.dp(ctx, 18).toFloat() else 0f }
        })).apply { setLayerWidth(1, Style.dp(ctx, 5)) }
        val p = Style.dp(ctx, padDp); setPadding(p + Style.dp(ctx, 4), p, p, p)
    }

    fun sectionTitle(ctx: Context, s: String, note: String? = null): View = Style.vbox(ctx).apply {
        addView(Style.text(ctx, s, 20f, Style.TEXT, Style.CONDENSED))
        if (note != null) addView(Style.text(ctx, note, 13f, Style.DIM).apply { setPadding(0, Style.dp(ctx, 2), 0, 0) })
    }

    /** Dark text field; [lines] > 1 makes it multi-line. */
    fun field(ctx: Context, hint: String, text: String = "", lines: Int = 1, id: Int = View.NO_ID): EditText = EditText(ctx).apply {
        if (id != View.NO_ID) this.id = id
        setText(text); this.hint = hint
        setTextColor(Style.TEXT); setHintTextColor(Style.FAINT); textSize = 16f
        background = Style.rounded(Style.SURFACE2, 12f, ctx, Style.alpha(Style.STROKE, 220))
        val p = Style.dp(ctx, 12); setPadding(p, p, p, p)
        if (lines > 1) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = lines; gravity = Gravity.TOP or Gravity.START
        } else { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; setSingleLine() }
    }

    fun numberField(ctx: Context, hint: String, value: Int?, id: Int = View.NO_ID): EditText = field(ctx, hint, value?.toString() ?: "", 1, id).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
    }

    /** A labelled field: small caption above the input. */
    fun labelled(ctx: Context, caption: String, input: View, note: String? = null): View = Style.vbox(ctx).apply {
        addView(Style.caption(ctx, caption))
        addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Style.dp(ctx, 6) })
        if (note != null) addView(Style.text(ctx, note, 12.5f, Style.FAINT).apply { setPadding(0, Style.dp(ctx, 4), 0, 0) })
    }

    fun row(ctx: Context, vararg views: View, gapDp: Int = 12): LinearLayout = Style.hbox(ctx).apply {
        gravity = Gravity.TOP
        views.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = Style.dp(ctx, gapDp) }) }
    }

    fun profileAccent(id: String?): Int = if (TrainingProfiles.byId(id)?.redAccent == true) RED else BLUE

    /** Session card for lists: date, profile, focus, entered numbers, first line of notes. */
    fun sessionCard(ctx: Context, s: TrainingSession, onClick: () -> Unit): View = accentCard(ctx, profileAccent(s.profileId), 14).apply {
        isClickable = true; setOnClickListener { onClick() }
        contentDescription = "Session ${dateTime(s.dateMs)}"
        addView(Style.hbox(ctx).apply {
            addView(Style.text(ctx, TrainingProfiles.byId(s.profileId)?.title ?: "Training", 18f, Style.TEXT, Style.CONDENSED), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Style.text(ctx, dateTime(s.dateMs), 13f, Style.DIM))
        })
        if (s.focus.isNotBlank()) addView(Style.text(ctx, "Focus: ${s.focus}", 14f, Style.DIM).apply { maxLines = 1 }, lp(ctx, 2))
        addView(Style.hbox(ctx).apply {
            addView(Style.pill(ctx, s.durationMin?.let { "$it MIN" } ?: "DURATION —", if (s.durationMin != null) Style.TEXT else Style.FAINT))
            addView(Style.pill(ctx, s.repetitions?.let { "$it RUNS" } ?: "RUNS —", if (s.repetitions != null) Style.TEXT else Style.FAINT),
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 6) })
            s.feeling?.let { addView(Style.pill(ctx, "FELT $it/5", Style.YELLOW), LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 6) }) }
            val done = s.goals.count { it.achieved == true }; val rev = s.goals.count { it.achieved != null }
            if (rev > 0) addView(Style.pill(ctx, "GOALS $done/$rev", Style.GREEN), LinearLayout.LayoutParams(-2, -2).apply { marginStart = Style.dp(ctx, 6) })
        }, lp(ctx, 8))
        val line = listOf(s.instructorFeedback, s.wentWell, s.notes).firstOrNull { it.isNotBlank() }
        if (line != null) addView(Style.text(ctx, "“${line.lines().first()}”", 14f, Style.TEXT).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, lp(ctx, 8))
    }

    /**
     * Asks before anything that shows the course on the glasses or the AR preview: only while
     * standing still, off the slope, where staff allow devices.
     */
    fun confirmStationary(a: Activity, what: String, then: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle("Before the $what")
            .setMessage("Use the $what only:\n\n• before or after your session,\n• off the slope and its platforms,\n• standing still, where staff allow phones and glasses.\n\n" +
                "${AlpineFactory.DEVICE_RULE}\n\nThe course is a visualisation; it is not anchored to anything real.")
            .setPositiveButton("I'm off the slope, in a permitted area") { _, _ -> then() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Small "VIRTUAL · NOT A FACILITY SETUP" pill. */
    fun virtualPill(ctx: Context): TextView = Style.pill(ctx, "VIRTUAL · NOT A FACILITY SETUP", Style.YELLOW)

    fun emptyNote(ctx: Context, s: String): TextView = Style.text(ctx, s, 15f, Style.DIM).apply {
        gravity = Gravity.CENTER; val p = Style.dp(ctx, 18); setPadding(p, p, p, p)
        background = Style.rounded(Color.TRANSPARENT, 14f, ctx, Style.alpha(Style.STROKE, 200))
    }
}
