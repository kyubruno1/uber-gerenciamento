package com.rota.copiloto.core

import java.time.Instant
import java.time.ZoneId

sealed class TrackerEvent {
    data class OfferShown(val offer: RideOffer, val evaluation: RideEvaluation) : TrackerEvent()
    data class OfferRefused(val offer: RideOffer, val evaluation: RideEvaluation) : TrackerEvent()
    data class RideAccepted(val ride: RecordedRide) : TrackerEvent()
    data class RideCompleted(val ride: RecordedRide) : TrackerEvent()
}

/**
 * Máquina de estados passiva (somente leitura) para detectar ofertas exibidas,
 * corridas aceitas e retorno ao modo online sem clicar em nada.
 */
class RideLifecycleTracker(
    private val acceptWindowMs: Long = 45_000L,
    private val minTripDurationBeforeCompleteMs: Long = 30_000L,
    private val offerDedupCooldownMs: Long = 20_000L
) {
    private sealed class State {
        data object Idle : State()
        data class OfferVisible(
            val offer: RideOffer,
            val evaluation: RideEvaluation,
            val firstSeenMs: Long,
            val lastSeenMs: Long
        ) : State()

        data class ActiveTrip(
            val ride: RecordedRide,
            val acceptedAtMs: Long
        ) : State()
    }

    private var state: State = State.Idle
    private var lastOfferFingerprint: String = ""
    private var lastOfferEmittedMs: Long = 0L

    fun onScreenParsed(
        screen: ParsedScreen,
        settings: PricingSettings,
        nowMs: Long = System.currentTimeMillis()
    ): List<TrackerEvent> {
        val events = mutableListOf<TrackerEvent>()

        when (screen.kind) {
            ScreenKind.OFFER -> {
                val offer = screen.offer ?: return events
                val evaluation = RideCalculator.evaluate(offer, settings)

                // Se já existe uma oferta diferente visível, guarda a anterior como recusada/substituída.
                val current = state
                if (current is State.OfferVisible && current.offer.fingerprint != offer.fingerprint) {
                    events.add(TrackerEvent.OfferRefused(current.offer, current.evaluation))
                }

                // Enquanto está em corrida ativa, ignora eventuais ofertas encadeadas sem sobrescrever a atual,
                // exceto para mostrar o overlay informativo de próxima corrida.
                val isDuplicate = offer.fingerprint == lastOfferFingerprint &&
                    (nowMs - lastOfferEmittedMs) < offerDedupCooldownMs

                if (!isDuplicate) {
                    lastOfferFingerprint = offer.fingerprint
                    lastOfferEmittedMs = nowMs
                    events.add(TrackerEvent.OfferShown(offer, evaluation))
                }

                if (current !is State.ActiveTrip) {
                    state = State.OfferVisible(
                        offer = offer,
                        evaluation = evaluation,
                        firstSeenMs = (current as? State.OfferVisible)
                            ?.takeIf { it.offer.fingerprint == offer.fingerprint }
                            ?.firstSeenMs ?: nowMs,
                        lastSeenMs = nowMs
                    )
                }
            }

            ScreenKind.ACTIVE_TRIP -> {
                val current = state
                if (current is State.OfferVisible && (nowMs - current.lastSeenMs) <= acceptWindowMs) {
                    val zone = ZoneId.systemDefault()
                    val dateStr = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toString()
                    val ride = RecordedRide(
                        sourceApp = current.offer.sourceApp,
                        status = RideStatus.ACCEPTED,
                        rideDate = dateStr,
                        acceptedAtMs = nowMs,
                        category = current.offer.category,
                        pickupAddress = current.offer.pickupAddress,
                        destinationAddress = current.offer.destinationAddress,
                        passengerRating = current.offer.passengerRating,
                        offeredFare = current.offer.grossFare,
                        finalFare = current.offer.grossFare,
                        pickupKm = current.offer.pickupKm,
                        tripKm = current.offer.tripKm,
                        totalKm = current.offer.totalKm,
                        durationMinutes = current.offer.totalMinutes,
                        estimatedCost = current.evaluation.totalCost,
                        netProfit = current.evaluation.netProfit,
                        rating = current.evaluation.rating,
                        fingerprint = current.offer.fingerprint,
                        updatedAtMs = nowMs,
                        synced = false
                    )
                    state = State.ActiveTrip(ride = ride, acceptedAtMs = nowMs)
                    if (settings.autoRecordEnabled) {
                        events.add(TrackerEvent.RideAccepted(ride))
                    }
                }
            }

            ScreenKind.ONLINE_IDLE -> {
                val current = state
                when (current) {
                    is State.OfferVisible -> {
                        events.add(TrackerEvent.OfferRefused(current.offer, current.evaluation))
                        state = State.Idle
                    }

                    is State.ActiveTrip -> {
                        if ((nowMs - current.acceptedAtMs) >= minTripDurationBeforeCompleteMs) {
                            val completed = current.ride.copy(
                                status = RideStatus.COMPLETED,
                                completedAtMs = nowMs,
                                updatedAtMs = nowMs,
                                synced = false
                            )
                            events.add(TrackerEvent.RideCompleted(completed))
                            state = State.Idle
                        }
                    }

                    State.Idle -> Unit
                }
            }

            ScreenKind.OTHER -> {
                val current = state
                if (current is State.OfferVisible && (nowMs - current.lastSeenMs) > acceptWindowMs) {
                    events.add(TrackerEvent.OfferRefused(current.offer, current.evaluation))
                    state = State.Idle
                }
            }
        }

        return events
    }

    fun clearActiveTrip() {
        if (state is State.ActiveTrip) {
            state = State.Idle
        }
    }

    fun hasActiveTrip(): Boolean = state is State.ActiveTrip
}
