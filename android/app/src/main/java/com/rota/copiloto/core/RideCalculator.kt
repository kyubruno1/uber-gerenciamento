package com.rota.copiloto.core

import kotlin.math.roundToLong

object RideCalculator {

    fun evaluate(offer: RideOffer, settings: PricingSettings): RideEvaluation {
        return evaluateAmounts(
            grossFare = offer.grossFare,
            totalKm = offer.totalKm,
            totalMinutes = offer.totalMinutes,
            settings = settings,
            passengerRating = offer.passengerRating,
            pickupAddress = offer.pickupAddress,
            destinationAddress = offer.destinationAddress
        )
    }

    fun evaluateAmounts(
        grossFare: Double,
        totalKm: Double,
        totalMinutes: Double,
        settings: PricingSettings,
        passengerRating: Double? = null,
        pickupAddress: String = "",
        destinationAddress: String = ""
    ): RideEvaluation {
        val safeKm = totalKm.coerceAtLeast(0.0)
        val safeMin = totalMinutes.coerceAtLeast(0.0)

        val fuelCost = if (settings.fuelMethod == "estimate" && settings.consumptionKmPerL > 0.0) {
            safeKm / settings.consumptionKmPerL * settings.fuelPricePerL.coerceAtLeast(0.0)
        } else {
            0.0
        }
        val maintenanceCost = safeKm * settings.maintenancePerKm.coerceAtLeast(0.0)
        val tiresCost = safeKm * settings.tiresPerKm.coerceAtLeast(0.0)
        val extraCost = safeKm * settings.extraCostPerKm.coerceAtLeast(0.0)
        val totalCost = roundMoney(fuelCost + maintenanceCost + tiresCost + extraCost)
        val netProfit = roundMoney(grossFare - totalCost)

        val grossPerKm = if (safeKm > 0.0) roundMoney(grossFare / safeKm) else null
        val netPerKm = if (safeKm > 0.0) roundMoney(netProfit / safeKm) else null
        val hours = safeMin / 60.0
        val grossPerHour = if (hours > 0.0) roundMoney(grossFare / hours) else null
        val netPerHour = if (hours > 0.0) roundMoney(netProfit / hours) else null

        val (baseRating, baseReason) = classify(
            netProfit = netProfit,
            grossPerKm = grossPerKm,
            netPerKm = netPerKm,
            netPerHour = netPerHour,
            settings = settings
        )

        val areaMatch = AreaMatcher.match(pickupAddress, destinationAddress, settings)
        val rating = if (areaMatch.kind == AreaMatchKind.AVOID) TrafficRating.RED else baseRating
        val reason = when (areaMatch.kind) {
            AreaMatchKind.AVOID -> "Região para evitar: ${areaMatch.keyword}"
            AreaMatchKind.HOME -> "Perto de casa (${areaMatch.keyword}) · $baseReason"
            AreaMatchKind.NONE -> baseReason
        }

        val kmRating = when {
            grossPerKm == null -> TrafficRating.YELLOW
            grossPerKm >= settings.greenMinPerKm -> TrafficRating.GREEN
            grossPerKm >= settings.yellowMinPerKm -> TrafficRating.YELLOW
            else -> TrafficRating.RED
        }
        val hourRating = when {
            netPerHour == null -> TrafficRating.YELLOW
            netPerHour >= settings.greenMinPerHour -> TrafficRating.GREEN
            netPerHour >= settings.yellowMinPerHour -> TrafficRating.YELLOW
            else -> TrafficRating.RED
        }
        val passengerStatus = passengerRating?.let { rating ->
            when {
                rating >= settings.passengerGreenMinRating -> TrafficRating.GREEN
                rating >= settings.passengerYellowMinRating -> TrafficRating.YELLOW
                else -> TrafficRating.RED
            }
        }

        return RideEvaluation(
            grossFare = roundMoney(grossFare),
            fuelCost = roundMoney(fuelCost),
            maintenanceCost = roundMoney(maintenanceCost),
            tiresCost = roundMoney(tiresCost),
            extraCost = roundMoney(extraCost),
            totalCost = totalCost,
            netProfit = netProfit,
            grossPerKm = grossPerKm,
            netPerKm = netPerKm,
            grossPerHour = grossPerHour,
            netPerHour = netPerHour,
            rating = rating,
            kmRating = kmRating,
            hourRating = hourRating,
            passengerRatingStatus = passengerStatus,
            areaMatch = areaMatch,
            reason = reason
        )
    }

    private fun classify(
        netProfit: Double,
        grossPerKm: Double?,
        netPerKm: Double?,
        netPerHour: Double?,
        settings: PricingSettings
    ): Pair<TrafficRating, String> {
        if (netProfit <= 0.0) {
            return TrafficRating.RED to "Lucro líquido negativo ou zerado"
        }

        val kmMetric = grossPerKm ?: 0.0
        val hourMetric = netPerHour ?: 0.0
        val hasKm = grossPerKm != null
        val hasHour = netPerHour != null

        val greenKmOk = !hasKm || kmMetric >= settings.greenMinPerKm
        val greenHourOk = !hasHour || hourMetric >= settings.greenMinPerHour
        val greenNetOk = netProfit >= settings.greenMinNetProfit

        if (greenKmOk && greenHourOk && greenNetOk) {
            return TrafficRating.GREEN to "Acima da meta de km, hora e lucro"
        }

        val yellowKmOk = !hasKm || kmMetric >= settings.yellowMinPerKm
        val yellowHourOk = !hasHour || hourMetric >= settings.yellowMinPerHour

        if (yellowKmOk && yellowHourOk) {
            val weakPoint = when {
                !greenKmOk -> "R$/km abaixo da meta verde"
                !greenHourOk -> "R$/hora abaixo da meta verde"
                else -> "Lucro líquido abaixo de R$ %.2f".format(settings.greenMinNetProfit)
            }
            return TrafficRating.YELLOW to weakPoint
        }

        val reason = when {
            hasKm && kmMetric < settings.yellowMinPerKm && hasHour && hourMetric < settings.yellowMinPerHour ->
                "R$/km e R$/h abaixo do mínimo"
            hasKm && kmMetric < settings.yellowMinPerKm ->
                "R$/km abaixo do mínimo"
            hasHour && hourMetric < settings.yellowMinPerHour ->
                "R$/h abaixo do mínimo"
            else ->
                "Abaixo das metas"
        }
        return TrafficRating.RED to reason
    }

    fun roundMoney(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return (value * 100.0).roundToLong() / 100.0
    }
}
