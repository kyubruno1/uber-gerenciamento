package com.rota.copiloto.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.rota.copiloto.core.AreaMatchKind
import com.rota.copiloto.core.PricingSettings
import com.rota.copiloto.core.RideEvaluation
import com.rota.copiloto.core.RideOffer
import com.rota.copiloto.core.TrafficRating
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Card flutuante compacto do Rota Copiloto:
 * - Pílulas coloridas independentes para R$/km, R$/hora e ★ Nota do passageiro
 * - Lucro líquido em destaque com custo descontado
 * - Avisos de região (Evitar / Perto de casa)
 * - Botões rápidos para abrir mapa do embarque e do desembarque (inclusive no modo compacto)
 * - Totalmente configurável: tempo de exibição, fonte, opacidade, largura e modo compacto
 */
class OverlayController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var lastY: Int = dp(64)
    private var hideRunnable: Runnable? = null

    fun show(offer: RideOffer, eval: RideEvaluation, settings: PricingSettings) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            removeInternal()

            val fs = settings.overlayFontScale.coerceIn(0.8f, 1.4f)
            val alphaInt = (settings.overlayOpacity.coerceIn(0.4f, 1.0f) * 255f).roundToInt()
            val borderColor = when (eval.areaMatch.kind) {
                AreaMatchKind.AVOID -> Color.parseColor("#DC2626")
                AreaMatchKind.HOME -> Color.parseColor("#0EA5E9")
                AreaMatchKind.NONE -> ratingSolid(eval.rating)
            }
            val bgColor = Color.argb(alphaInt, 11, 18, 22)

            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(9), dp(12), dp(10))
                background = rounded(bgColor, dp(16), strokeColor = borderColor, strokeWidth = dp(2))
                elevation = dp(12).toFloat()
            }

            // 1. Header compacto: badge categoria · bruto · total km/min · fechar
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val catBadge = TextView(context).apply {
                text = " ${offer.category} "
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f * fs)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = rounded(borderColor, dp(6))
            }
            val headerMeta = TextView(context).apply {
                text = "  ${brl(eval.grossFare)}  ·  %.1f km · %.0f min".format(
                    ptBr,
                    offer.totalKm,
                    offer.totalMinutes
                )
                setTextColor(Color.parseColor("#E5E7EB"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * fs)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val closeBtn = TextView(context).apply {
                text = "×"
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f * fs)
                setPadding(dp(8), 0, dp(2), 0)
                setOnClickListener { hide() }
            }
            header.addView(catBadge)
            header.addView(headerMeta)
            header.addView(closeBtn)
            root.addView(header)

            if (eval.areaMatch.kind != AreaMatchKind.NONE) {
                val isAvoid = eval.areaMatch.kind == AreaMatchKind.AVOID
                val areaBanner = TextView(context).apply {
                    text = if (isAvoid) {
                        "⚠ EVITAR: ${eval.areaMatch.keyword.uppercase(ptBr)}"
                    } else {
                        "🏠 PERTO DE CASA: ${eval.areaMatch.keyword.uppercase(ptBr)}"
                    }
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f * fs)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    background = rounded(
                        Color.parseColor(if (isAvoid) "#991B1B" else "#0369A1"),
                        dp(7)
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                }
                root.addView(areaBanner)
            }

            // 2. Grade de pílulas coloridas: R$/km | R$/hora | ★ Nota
            val pillRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
            }

            pillRow.addView(
                metricPill(
                    label = "R$/KM",
                    value = eval.grossPerKm?.let { "R$ %.2f".format(ptBr, it) } ?: "—",
                    sub = eval.netPerKm?.let { "líq. %.2f".format(ptBr, it) } ?: "",
                    bgColor = ratingSolid(eval.kmRating),
                    fontScale = fs,
                    compact = settings.overlayCompactMode
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
            )

            pillRow.addView(
                metricPill(
                    label = "R$/HORA",
                    value = eval.netPerHour?.let { "R$ %.0f".format(ptBr, it) } ?: "—",
                    sub = eval.grossPerHour?.let { "bruto %.0f".format(ptBr, it) } ?: "",
                    bgColor = ratingSolid(eval.hourRating),
                    fontScale = fs,
                    compact = settings.overlayCompactMode
                ),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (settings.overlayShowPassengerRating) marginEnd = dp(6)
                }
            )

            if (settings.overlayShowPassengerRating) {
                val pStatus = eval.passengerRatingStatus
                val pColor = if (pStatus != null) ratingSolid(pStatus) else Color.parseColor("#334155")
                val pVal = offer.passengerRating?.let { "★ %.2f".format(ptBr, it) } ?: "★ —"
                val pSub = when (pStatus) {
                    TrafficRating.GREEN -> "ótima"
                    TrafficRating.YELLOW -> "atenção"
                    TrafficRating.RED -> "baixa"
                    null -> "sem nota"
                }
                pillRow.addView(
                    metricPill(
                        label = "NOTA",
                        value = pVal,
                        sub = pSub,
                        bgColor = pColor,
                        fontScale = fs,
                        compact = settings.overlayCompactMode
                    ),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.85f)
                )
            }
            root.addView(pillRow)

            // 3. Faixa de Lucro Líquido em destaque
            val netBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = rounded(Color.argb(alphaInt, 20, 32, 38), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(7) }
            }
            val netTitle = TextView(context).apply {
                text = "LÍQUIDO"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f * fs)
                typeface = Typeface.DEFAULT_BOLD
            }
            val netValue = TextView(context).apply {
                text = "  ${brl(eval.netProfit)}"
                setTextColor(if (eval.netProfit >= 0) Color.parseColor("#86EFAC") else Color.parseColor("#FCA5A5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * fs)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val costChip = TextView(context).apply {
                text = "- ${brl(eval.totalCost)} custo"
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f * fs)
            }
            netBar.addView(netTitle)
            netBar.addView(netValue)
            netBar.addView(costChip)
            root.addView(netBar)

            // 4. Endereços / Botões de mapa (Embarque / Desembarque)
            if (!settings.overlayCompactMode) {
                val addrLine = buildString {
                    if (offer.pickupAddress.isNotBlank()) append("📍 ${offer.pickupAddress}")
                    if (offer.destinationAddress.isNotBlank()) {
                        if (isNotEmpty()) append("\n")
                        append("🏁 ${offer.destinationAddress}")
                    }
                }
                if (addrLine.isNotBlank()) {
                    val addrView = TextView(context).apply {
                        text = addrLine
                        setTextColor(Color.parseColor("#CBD5E1"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fs)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(2), dp(6), dp(2), 0)
                    }
                    root.addView(addrView)
                }
            }

            if (settings.overlayShowMapButtons &&
                (offer.pickupAddress.isNotBlank() || offer.destinationAddress.isNotBlank())
            ) {
                val mapRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(if (settings.overlayCompactMode) 5 else 7), 0, 0)
                }
                val vPad = if (settings.overlayCompactMode) 5 else 7
                if (offer.pickupAddress.isNotBlank()) {
                    mapRow.addView(
                        actionButton("📍 Embarque", fs, vPad) {
                            MapIntents.openAddress(context, offer.pickupAddress)
                            hide()
                        },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (offer.destinationAddress.isNotBlank()) marginEnd = dp(6)
                        }
                    )
                }
                if (offer.destinationAddress.isNotBlank()) {
                    mapRow.addView(
                        actionButton("🏁 Desembarque", fs, vPad) {
                            MapIntents.openAddress(context, offer.destinationAddress)
                            hide()
                        },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    )
                }
                root.addView(mapRow)
            }

            if (!settings.overlayCompactMode && eval.reason.isNotBlank()) {
                val reasonView = TextView(context).apply {
                    text = eval.reason
                    setTextColor(Color.parseColor("#94A3B8"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f * fs)
                    setPadding(dp(2), dp(4), dp(2), 0)
                }
                root.addView(reasonView)
            }

            val widthPct = settings.overlayWidthPercent.coerceIn(80, 100) / 100f
            val cardWidth = (context.resources.displayMetrics.widthPixels * widthPct).roundToInt() - dp(12)

            val params = WindowManager.LayoutParams(
                cardWidth,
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
            root.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialY = params.y
                        initialTouchY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val updatedY = (initialY + (event.rawY - initialTouchY)).toInt()
                            .coerceIn(dp(24), context.resources.displayMetrics.heightPixels - dp(240))
                        params.y = updatedY
                        lastY = updatedY
                        runCatching { windowManager.updateViewLayout(root, params) }
                        true
                    }
                    else -> false
                }
            }

            runCatching {
                windowManager.addView(root, params)
                currentView = root
                val runnable = Runnable { removeInternal() }
                hideRunnable = runnable
                mainHandler.postDelayed(runnable, settings.overlayDurationSeconds.coerceIn(5, 60) * 1000L)
            }
        }
    }

    fun hide() {
        mainHandler.post { removeInternal() }
    }

    private fun metricPill(
        label: String,
        value: String,
        sub: String,
        bgColor: Int,
        fontScale: Float,
        compact: Boolean
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = rounded(bgColor, dp(10))

        addView(
            TextView(context).apply {
                text = label
                setTextColor(Color.parseColor("#E2E8F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f * fontScale)
                typeface = Typeface.DEFAULT_BOLD
            }
        )
        addView(
            TextView(context).apply {
                text = value
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f * fontScale)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
            }
        )
        if (!compact && sub.isNotBlank()) {
            addView(
                TextView(context).apply {
                    text = sub
                    setTextColor(Color.parseColor("#F1F5F9"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f * fontScale)
                    maxLines = 1
                }
            )
        }
    }

    private fun actionButton(label: String, fontScale: Float, verticalPadDp: Int = 7, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.0f * fontScale)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(verticalPadDp), dp(8), dp(verticalPadDp))
            background = rounded(Color.parseColor("#1E293B"), dp(9), strokeColor = Color.parseColor("#475569"), strokeWidth = dp(1))
            setOnClickListener { onClick() }
        }

    private fun ratingSolid(rating: TrafficRating): Int = when (rating) {
        TrafficRating.GREEN -> Color.parseColor("#15803D")
        TrafficRating.YELLOW -> Color.parseColor("#B45309")
        TrafficRating.RED -> Color.parseColor("#B91C1C")
    }

    private fun rounded(
        color: Int,
        radiusPx: Int,
        strokeColor: Int? = null,
        strokeWidth: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx.toFloat()
        if (strokeColor != null && strokeWidth > 0) setStroke(strokeWidth, strokeColor)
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

    private fun brl(value: Double): String = "R$ %.2f".format(ptBr, value)

    companion object {
        private val ptBr = Locale("pt", "BR")
    }
}
