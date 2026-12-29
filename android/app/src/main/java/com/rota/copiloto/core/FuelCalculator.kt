package com.rota.copiloto.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class FuelLog(
    val id: String = UUID.randomUUID().toString(),
    val fillDate: String = LocalDate.now(ZoneId.systemDefault()).toString(),
    val filledAtMs: Long = System.currentTimeMillis(),
    val odometerKm: Double,
    val liters: Double,
    val pricePerLiter: Double,
    val totalAmount: Double = RideCalculator.roundMoney(liters * pricePerLiter),
    val fullTank: Boolean = true,
    val station: String = "",
    val notes: String = "",
    val deleted: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val synced: Boolean = false
) {
    fun filledAtIso(): String = Instant.ofEpochMilli(filledAtMs).toString()
    fun updatedAtIso(): String = Instant.ofEpochMilli(updatedAtMs).toString()
}

data class FuelInterval(
    val logId: String,
    val kmDriven: Double,
    val litersUsed: Double,
    val kmPerLiter: Double
)

data class FuelSummary(
    val activeLogsCount: Int = 0,
    val fullTankCount: Int = 0,
    val latestPricePerLiter: Double? = null,
    val latestFillDate: String? = null,
    val averageKmPerL: Double? = null,
    val lastTankKmPerL: Double? = null,
    val validIntervals: Int = 0,
    val totalTrackedKm: Double = 0.0,
    val totalLiters: Double = 0.0,
    val totalSpent: Double = 0.0,
    val intervalsByLogId: Map<String, FuelInterval> = emptyMap()
)

/**
 * Calcula automaticamente:
 * - Preço por litro: sempre o preço do abastecimento mais recente.
 * - Consumo médio (km/L): média ponderada entre abastecimentos de tanque cheio,
 *   somando eventuais abastecimentos parciais feitos no intervalo.
 */
object FuelCalculator {

    private const val MIN_REALISTIC_KM_PER_L = 2.0
    private const val MAX_REALISTIC_KM_PER_L = 45.0

    fun summarize(rawLogs: List<FuelLog>): FuelSummary {
        val active = rawLogs.filter { !it.deleted && it.liters > 0.0 }
        if (active.isEmpty()) return FuelSummary()

        // Último preço = abastecimento mais recente (data, depois timestamp, depois hodômetro).
        val latestWithPrice = active
            .filter { it.pricePerLiter > 0.0 }
            .maxWithOrNull(compareBy<FuelLog>({ it.fillDate }, { it.filledAtMs }, { it.odometerKm }))

        val sortedByOdo = active
            .filter { it.odometerKm > 0.0 }
            .sortedWith(compareBy<FuelLog>({ it.odometerKm }, { it.filledAtMs }))

        var anchorOdo: Double? = null
        var accumLiters = 0.0
        var totalIntervalKm = 0.0
        var totalIntervalLiters = 0.0
        var lastTankKmPerL: Double? = null
        var validIntervals = 0
        val intervalsByLogId = mutableMapOf<String, FuelInterval>()

        for (log in sortedByOdo) {
            if (anchorOdo == null) {
                if (log.fullTank) {
                    anchorOdo = log.odometerKm
                    accumLiters = 0.0
                }
                continue
            }

            accumLiters += log.liters
            if (log.fullTank) {
                val deltaKm = log.odometerKm - anchorOdo
                if (deltaKm > 0.0 && accumLiters > 0.0) {
                    val ratio = deltaKm / accumLiters
                    if (ratio in MIN_REALISTIC_KM_PER_L..MAX_REALISTIC_KM_PER_L) {
                        val roundedRatio = RideCalculator.roundMoney(ratio)
                        val roundedKm = RideCalculator.roundMoney(deltaKm)
                        intervalsByLogId[log.id] = FuelInterval(
                            logId = log.id,
                            kmDriven = roundedKm,
                            litersUsed = accumLiters,
                            kmPerLiter = roundedRatio
                        )
                        totalIntervalKm += deltaKm
                        totalIntervalLiters += accumLiters
                        lastTankKmPerL = roundedRatio
                        validIntervals++
                    }
                }
                anchorOdo = log.odometerKm
                accumLiters = 0.0
            }
        }

        val averageKmPerL = if (totalIntervalLiters > 0.0 && totalIntervalKm > 0.0) {
            RideCalculator.roundMoney(totalIntervalKm / totalIntervalLiters)
        } else {
            null
        }

        return FuelSummary(
            activeLogsCount = active.size,
            fullTankCount = active.count { it.fullTank && it.odometerKm > 0.0 },
            latestPricePerLiter = latestWithPrice?.pricePerLiter,
            latestFillDate = latestWithPrice?.fillDate,
            averageKmPerL = averageKmPerL,
            lastTankKmPerL = lastTankKmPerL,
            validIntervals = validIntervals,
            totalTrackedKm = RideCalculator.roundMoney(totalIntervalKm),
            totalLiters = active.sumOf { it.liters },
            totalSpent = RideCalculator.roundMoney(active.sumOf { it.totalAmount }),
            intervalsByLogId = intervalsByLogId
        )
    }

    /**
     * Aplica automaticamente o último preço do litro e (quando houver 2+ tanques cheios)
     * o consumo real calculado nas configurações de cálculo.
     */
    fun applyToSettings(settings: PricingSettings, summary: FuelSummary): PricingSettings {
        return settings.copy(
            fuelPricePerL = summary.latestPricePerLiter ?: settings.fuelPricePerL,
            consumptionKmPerL = summary.averageKmPerL ?: settings.consumptionKmPerL
        )
    }
}
