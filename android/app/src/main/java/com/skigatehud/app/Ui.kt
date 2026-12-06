package com.skigatehud.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.skigatehud.core.gps.GpsLevel
import java.util.Locale

/** Small helpers so programmatic screens share the dashboard's look. */
object Ui {
    fun dp(ctx: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun text(ctx: Context, s: CharSequence = "", sizeSp: Float = 15f, color: Int = R.color.hud_text, bold: Boolean = false, mono: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s; textSize = sizeSp; setTextColor(ctx.getColor(color))
            typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    fun label(ctx: Context, s: CharSequence) = text(ctx, s, 13f, R.color.hud_dim, bold = true).apply { letterSpacing = 0.15f }

    fun button(ctx: Context, s: CharSequence, weight: Float = 1f, onClick: (View) -> Unit): Button =
        Button(ctx).apply {
            text = s; textSize = 13f; isAllCaps = true
            setTextColor(ctx.getColorStateList(R.color.button_text))
            setBackgroundResource(R.drawable.button_bg); stateListAnimator = null
            typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.06f
            layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 50), weight).apply { marginStart = dp(ctx, 3); marginEnd = dp(ctx, 3) }
            setOnClickListener(onClick)
        }

    fun row(ctx: Context, vararg views: View) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }

    fun levelColor(level: GpsLevel) = when (level) {
        GpsLevel.GOOD -> R.color.good
        GpsLevel.FAIR -> R.color.fair
        else -> R.color.bad
    }

    fun distance(m: Double) = if (m < 1000) String.format(Locale.US, "%.0f m", m) else String.format(Locale.US, "%.2f km", m / 1000)

    fun hideSystemBars(a: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            a.window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            a.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        }
    }

    /** Current display rotation (Surface.ROTATION_*). */
    fun displayRotation(a: Activity): Int =
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { a.display?.rotation }.getOrNull() else null)
            ?: @Suppress("DEPRECATION") a.windowManager.defaultDisplay.rotation

    const val REQ_LOCATION = 41

    /** Location (fine + coarse) and, on Android 13+, notifications for the recording service. */
    fun requestLocation(a: Activity) {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        a.requestPermissions(perms.toTypedArray(), REQ_LOCATION)
    }
}
