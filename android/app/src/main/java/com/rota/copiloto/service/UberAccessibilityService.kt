package com.rota.copiloto.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.rota.copiloto.RotaApp
import com.rota.copiloto.core.RideLifecycleTracker
import com.rota.copiloto.core.ScreenKind
import com.rota.copiloto.core.TrackerEvent
import com.rota.copiloto.core.UberOfferParser

/**
 * Serviço estritamente SOMENTE LEITURA para ler cards de oferta e estado da corrida
 * no app Uber Driver (com.ubercab.driver). Nunca executa cliques nem gestos.
 */
class UberAccessibilityService : AccessibilityService() {

    private lateinit var overlay: OverlayController
    private val tracker = RideLifecycleTracker()
    private var lastEventTimeMs = 0L
    private var lastDiagnosticHash = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlay = OverlayController(this)
        (application as? RotaApp)?.repository?.setAccessibilityActive(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != UBER_DRIVER_PACKAGE) return

        val now = System.currentTimeMillis()
        // Nunca descarta transição de tela/janela (evita perder oferta rápida ou aceite logo após recusa).
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange && now - lastEventTimeMs < 140L) return
        lastEventTimeMs = now

        val lines = collectAllUberWindowTexts()
        if (lines.isEmpty()) return

        val repo = (application as? RotaApp)?.repository ?: return
        val settings = repo.settings.value
        if (settings.readingPaused) {
            overlay.hide()
            return
        }
        val parsed = UberOfferParser.parse(lines, now)

        if (settings.diagnosticCaptureEnabled) {
            val raw = lines.distinct().joinToString(" | ").take(2000)
            val hash = (parsed.kind.name + raw).hashCode()
            if (hash != lastDiagnosticHash) {
                lastDiagnosticHash = hash
                repo.saveDiagnostic(parsed.kind.name, raw)
            }
        }

        val events = tracker.onScreenParsed(parsed, settings, now)
        val hasOfferShown = events.any { it is TrackerEvent.OfferShown }
        for (ev in events) {
            when (ev) {
                is TrackerEvent.OfferShown -> {
                    if (settings.overlayEnabled) {
                        overlay.show(ev.offer, ev.evaluation, settings)
                    }
                    if (settings.offerNotificationsEnabled) {
                        RideNotificationManager.showOfferNotification(this, ev.offer, ev.evaluation)
                    }
                }

                is TrackerEvent.OfferRefused -> {
                    repo.recordRefusedOffer(ev.offer, ev.evaluation)
                    if (!hasOfferShown) {
                        overlay.hide()
                    }
                }

                is TrackerEvent.RideAccepted -> {
                    overlay.hide()
                    repo.recordAcceptedRide(ev.ride)
                    RideNotificationManager.showRideNotification(this, ev.ride, completed = false)
                }

                is TrackerEvent.RideCompleted -> {
                    repo.recordCompletedRide(ev.ride)
                    RideNotificationManager.showRideNotification(this, ev.ride, completed = true)
                }
            }
        }

        if (parsed.kind == ScreenKind.ONLINE_IDLE || parsed.kind == ScreenKind.ACTIVE_TRIP) {
            if (!hasOfferShown) {
                overlay.hide()
            }
        }
    }

    override fun onInterrupt() {
        if (::overlay.isInitialized) overlay.hide()
    }

    override fun onDestroy() {
        if (::overlay.isInitialized) overlay.hide()
        (application as? RotaApp)?.repository?.setAccessibilityActive(false)
        super.onDestroy()
    }

    private fun collectAllUberWindowTexts(): List<String> {
        val out = mutableListOf<String>()
        // Lê tanto a janela ativa quanto janelas/popups interativos da Uber (ex.: card flutuante de oferta).
        val roots = mutableListOf<AccessibilityNodeInfo>()
        runCatching {
            windows?.forEach { win ->
                val r = win.root ?: return@forEach
                if (r.packageName?.toString() == UBER_DRIVER_PACKAGE) {
                    roots.add(r)
                }
            }
        }
        if (roots.isEmpty()) {
            rootInActiveWindow?.takeIf { it.packageName?.toString() == UBER_DRIVER_PACKAGE }?.let { roots.add(it) }
        }
        for (r in roots) {
            collectTexts(r, out, depth = 0)
        }
        return out
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 24 || out.size > 160) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectTexts(child, out, depth + 1)
        }
    }

    companion object {
        const val UBER_DRIVER_PACKAGE = "com.ubercab.driver"
    }
}
