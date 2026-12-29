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
    private val falseActiveResetMs: Long = 15_000L,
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

                // Se já existe uma oferta diferente visível, registra a anterior como recusada/substituída.
                val current = state
                if (current is State.OfferVisible && current.offer.fingerprint != offer.fingerprint) {
                    events.add(TrackerEvent.OfferRefused(current.offer, current.evaluation))
                    lastOfferFingerprint = ""
                    lastOfferEmittedMs = 0L
                }

                // Só aplica dedup se a MESMA oferta ainda estiver visível (ou acabou de ser emitida em ActiveTrip).
                // Se a oferta anterior saiu de tela / foi recusada, tocar de novo deve mostrar imediatamente.
                val isSameVisibleOffer = current is State.OfferVisible &&
                    current.offer.fingerprint == offer.fingerprint &&
                    (nowMs - lastOfferEmittedMs) < offerDedupCooldownMs
                val isSameActiveDuplicate = current is State.ActiveTrip &&
                    offer.fingerprint == lastOfferFingerprint &&
                    (nowMs - lastOfferEmittedMs) < offerDedupCooldownMs

                if (!isSameVisibleOffer && !isSameActiveDuplicate) {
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
                    lastOfferFingerprint = ""
                    lastOfferEmittedMs = 0L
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
                        lastOfferFingerprint = ""
                        lastOfferEmittedMs = 0L
                    }

                    is State.ActiveTrip -> {
                        val elapsed = nowMs - current.acceptedAtMs
                        if (elapsed >= minTripDurationBeforeCompleteMs) {
                            val completed = current.ride.copy(
                                status = RideStatus.COMPLETED,
                                completedAtMs = nowMs,
                                updatedAtMs = nowMs,
                                synced = false
                            )
                            events.add(TrackerEvent.RideCompleted(completed))
                            state = State.Idle
                            lastOfferFingerprint = ""
                            lastOfferEmittedMs = 0L
                        } else if (elapsed <= falseActiveResetMs) {
                            // Se voltou para tela online muito rápido, provavelmente foi um flash de mapa / falso aceite;
                            // libera o estado para não bloquear a próxima corrida real.
                            state = State.Idle
                            lastOfferFingerprint = ""
                            lastOfferEmittedMs = 0L
                        }
                    }

                    State.Idle -> {
                        lastOfferFingerprint = ""
                        lastOfferEmittedMs = 0L
                    }
                }
            }

            ScreenKind.OTHER -> {
                val current = state
                if (current is State.OfferVisible && (nowMs - current.lastSeenMs) > acceptWindowMs) {
                    events.add(TrackerEvent.OfferRefused(current.offer, current.evaluation))
                    state = State.Idle
                    lastOfferFingerprint = ""
                    lastOfferEmittedMs = 0L
                }
            }
        }

        return events
    }

    fun clearActiveTrip() {
        if (state is State.ActiveTrip) {
            state = State.Idle
            lastOfferFingerprint = ""
            lastOfferEmittedMs = 0L
        }
    }

    fun hasActiveTrip(): Boolean = state is State.ActiveTrip
}
