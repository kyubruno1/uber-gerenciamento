package com.rota.copiloto.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

enum class TrafficRating(val label: String) {
    GREEN("Boa"),
    YELLOW("Avaliar"),
    RED("Baixa")
}

enum class RideStatus(val wireName: String, val label: String) {
    ACCEPTED("accepted", "Aceita"),
    COMPLETED("completed", "Concluída"),
    CONFIRMED("confirmed", "Confirmada"),
    DISCARDED("discarded", "Descartada");

    companion object {
        fun fromWire(value: String?): RideStatus =
            entries.firstOrNull { it.wireName.equals(value, ignoreCase = true) } ?: ACCEPTED
    }
}

enum class AreaMatchKind {
    NONE,
    AVOID,
    HOME
}

data class AreaMatch(
    val kind: AreaMatchKind = AreaMatchKind.NONE,
    val keyword: String = ""
)

data class MaintenanceItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val intervalKm: Double,
    val lastOdoKm: Double = 0.0
)

data class PricingSettings(
    val vehicleName: String = "Meu carro",
    val fuelMethod: String = "estimate", // "estimate" | "real"
    val consumptionKmPerL: Double = 10.0,
    val fuelPricePerL: Double = 5.80,
    val maintenancePerKm: Double = 0.18,
    val tiresPerKm: Double = 0.08,
    val extraCostPerKm: Double = 0.0,
    val greenMinPerKm: Double = 2.00,
    val yellowMinPerKm: Double = 1.40,
    val greenMinPerHour: Double = 45.0,
    val yellowMinPerHour: Double = 30.0,
    val greenMinNetProfit: Double = 8.0,
    val overlayDurationSeconds: Int = 15,
    val overlayFontScale: Float = 1.0f,
    val overlayOpacity: Float = 0.94f,
    val overlayWidthPercent: Int = 94,
    val overlayCompactMode: Boolean = false,
    val overlayShowPassengerRating: Boolean = true,
    val overlayShowMapButtons: Boolean = true,
    val offerNotificationsEnabled: Boolean = true,
    val passengerGreenMinRating: Double = 4.85,
    val passengerYellowMinRating: Double = 4.70,
    val overlayEnabled: Boolean = true,
    val autoRecordEnabled: Boolean = true,
    val readingPaused: Boolean = false,
    val goHomeMode: Boolean = false,
    val avoidAreas: String = "",
    val homeAreas: String = "",
    val goalMode: String = "net", // "net" | "gross"
    val dailyGoalAmount: Double = 250.0,
    val weeklyGoalAmount: Double = 1500.0,
    val monthlyGoalAmount: Double = 6000.0,
    val currentOdometerFallbackKm: Double = 0.0,
    val maintenanceItems: List<MaintenanceItem> = defaultMaintenanceItems(),
    val diagnosticCaptureEnabled: Boolean = false
) {
    fun costPerKm(): Double {
        val fuelPerKm = if (fuelMethod == "estimate" && consumptionKmPerL > 0.0) {
            fuelPricePerL / consumptionKmPerL
        } else {
            0.0
        }
        return fuelPerKm + maintenancePerKm.coerceAtLeast(0.0) +
            tiresPerKm.coerceAtLeast(0.0) + extraCostPerKm.coerceAtLeast(0.0)
    }

    companion object {
        fun defaultMaintenanceItems(): List<MaintenanceItem> = listOf(
            MaintenanceItem(id = "oil", name = "Troca de óleo", intervalKm = 10_000.0, lastOdoKm = 0.0),
            MaintenanceItem(id = "tires", name = "Rodízio de pneus", intervalKm = 10_000.0, lastOdoKm = 0.0),
            MaintenanceItem(id = "service", name = "Revisão geral", intervalKm = 20_000.0, lastOdoKm = 0.0)
        )
    }
}

data class RideOffer(
    val sourceApp: String = "uber",
    val grossFare: Double,
    val pickupKm: Double,
    val tripKm: Double,
    val pickupMinutes: Double,
    val tripMinutes: Double,
    val category: String = "Uber",
    val pickupAddress: String = "",
    val destinationAddress: String = "",
    val passengerRating: Double? = null,
    val timestampMs: Long = System.currentTimeMillis(),
    val fingerprint: String = "",
    val rawSnippet: String = ""
) {
    val totalKm: Double get() = (pickupKm + tripKm).coerceAtLeast(0.0)
    val totalMinutes: Double get() = (pickupMinutes + tripMinutes).coerceAtLeast(0.0)
}

data class RideEvaluation(
    val grossFare: Double,
    val fuelCost: Double,
    val maintenanceCost: Double,
    val tiresCost: Double,
    val extraCost: Double,
    val totalCost: Double,
    val netProfit: Double,
    val grossPerKm: Double?,
    val netPerKm: Double?,
    val grossPerHour: Double?,
    val netPerHour: Double?,
    val rating: TrafficRating,
    val kmRating: TrafficRating = rating,
    val hourRating: TrafficRating = rating,
    val passengerRatingStatus: TrafficRating? = null,
    val areaMatch: AreaMatch = AreaMatch(),
    val reason: String
)

data class RecordedRide(
    val id: String = UUID.randomUUID().toString(),
    val sourceApp: String = "uber",
    val status: RideStatus = RideStatus.ACCEPTED,
    val rideDate: String = LocalDate.now(ZoneId.systemDefault()).toString(),
    val acceptedAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null,
    val category: String = "Uber",
    val pickupAddress: String = "",
    val destinationAddress: String = "",
    val passengerRating: Double? = null,
    val offeredFare: Double,
    val finalFare: Double = offeredFare,
    val tips: Double = 0.0,
    val tolls: Double = 0.0,
    val pickupKm: Double = 0.0,
    val tripKm: Double = 0.0,
    val totalKm: Double = pickupKm + tripKm,
    val durationMinutes: Double = 0.0,
    val estimatedCost: Double = 0.0,
    val netProfit: Double = 0.0,
    val rating: TrafficRating = TrafficRating.YELLOW,
    val notes: String = "",
    val fingerprint: String = "",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val synced: Boolean = false
) {
    val grossTotal: Double get() = finalFare + tips + tolls

    fun acceptedAtIso(): String = Instant.ofEpochMilli(acceptedAtMs).toString()
    fun completedAtIso(): String? = completedAtMs?.let { Instant.ofEpochMilli(it).toString() }
    fun updatedAtIso(): String = Instant.ofEpochMilli(updatedAtMs).toString()
}

data class OfferLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val sourceApp: String = "uber",
    val category: String = "Uber",
    val grossFare: Double,
    val totalKm: Double,
    val totalMinutes: Double,
    val netProfit: Double,
    val rating: TrafficRating,
    val accepted: Boolean,
    val passengerRating: Double? = null,
    val destinationHint: String = "",
    val fingerprint: String = ""
)
