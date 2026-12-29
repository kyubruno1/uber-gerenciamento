package com.rota.copiloto.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.rota.copiloto.core.RideEvaluation
import com.rota.copiloto.core.RideOffer
import com.rota.copiloto.core.TrafficRating
import java.util.Locale

class OverlayController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var lastY: Int = dp(76)
    private var hideRunnable: Runnable? = null

    fun show(offer: RideOffer, eval: RideEvaluation, durationSeconds: Int) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            removeInternal()

            val accentColor = when (eval.rating) {
                TrafficRating.GREEN -> Color.parseColor("#16A34A")
                TrafficRating.YELLOW -> Color.parseColor("#D97706")
                TrafficRating.RED -> Color.parseColor("#DC2626")
            }
            val bgColor = Color.parseColor("#F00E171A")

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(2), accentColor)
                }
                elevation = dp(10).toFloat()
            }

            // Header row: Badge + category + close button
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val badge = TextView(context).apply {
                text = " ${eval.rating.label.uppercase(Locale.getDefault())}  "
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), dp(2), dp(8), dp(2))
                background = GradientDrawable().apply {
                    setColor(accentColor)
                    cornerRadius = dp(8).toFloat()
                }
            }
            val title = TextView(context).apply {
                text = "  ${offer.category} · Bruto ${brl(eval.grossFare)}"
                setTextColor(Color.parseColor("#D1D5DB"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val closeBtn = TextView(context).apply {
                text = "×"
                setTextColor(Color.parseColor("#9CA3AF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setPadding(dp(8), 0, dp(2), 0)
                setOnClickListener { hide() }
            }
            header.addView(badge)
            header.addView(title)
            header.addView(closeBtn)

            // Main Net Profit line
            val netLine = TextView(context).apply {
                text = "Líquido ${brl(eval.netProfit)}"
                setTextColor(if (eval.netProfit >= 0) Color.WHITE else Color.parseColor("#FCA5A5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(4), 0, dp(2))
            }

            // Metrics row
            val metricsText = buildString {
                append(eval.grossPerKm?.let { "${brl(it)}/km bruto" } ?: "—/km")
                append("  ·  ")
                append(eval.netPerKm?.let { "${brl(it)}/km líq." } ?: "—")
                append("  ·  ")
                append(eval.netPerHour?.let { "${brl(it)}/h líq." } ?: "—/h")
            }
            val metrics = TextView(context).apply {
                text = metricsText
                setTextColor(Color.parseColor("#E5E7EB"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
            }

            // Details line
            val detailsText = "Total %.1f km · %.0f min · Custo %s".format(
                Locale("pt", "BR"),
                offer.totalKm,
                offer.totalMinutes,
                brl(eval.totalCost)
            )
            val details = TextView(context).apply {
                text = "$detailsText\n${eval.reason}"
                setTextColor(Color.parseColor("#9CA3AF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(3), 0, 0)
            }

            card.addView(header)
            card.addView(netLine)
            card.addView(metrics)
            card.addView(details)

            val params = WindowManager.LayoutParams(
                context.resources.displayMetrics.widthPixels - dp(24),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = 0
                y = lastY
            }

            var initialY = 0
            var initialTouchY = 0f
            card.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialY = params.y
                        initialTouchY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val updatedY = (initialY + (event.rawY - initialTouchY)).toInt()
                            .coerceIn(dp(24), context.resources.displayMetrics.heightPixels - dp(220))
                        params.y = updatedY
                        lastY = updatedY
                        runCatching { windowManager.updateViewLayout(card, params) }
                        true
                    }
                    else -> false
                }
            }

            runCatching {
                windowManager.addView(card, params)
                currentView = card
                val runnable = Runnable { removeInternal() }
                hideRunnable = runnable
                mainHandler.postDelayed(runnable, durationSeconds.coerceIn(5, 60) * 1000L)
            }
        }
    }

    fun hide() {
        mainHandler.post { removeInternal() }
    }

    private fun removeInternal() {
        hideRunnable?.let { mainHandler.removeCallbacks(it) }
        hideRunnable = null
        currentView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        currentView = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()

    private fun brl(value: Double): String = "R$ %.2f".format(Locale("pt", "BR"), value)
}
