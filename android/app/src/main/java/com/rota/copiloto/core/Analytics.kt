package com.rota.copiloto.core

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

object AreaMatcher {

    fun parseKeywords(raw: String): List<String> =
        raw.split(',', ';', '\n')
            .map { normalize(it.trim()) }
            .filter { it.length >= 2 }
            .distinct()

    fun match(pickup: String, destination: String, settings: PricingSettings): AreaMatch {
        val text = normalize("$pickup $destination")
        if (text.isBlank()) return AreaMatch()

        val avoid = parseKeywords(settings.avoidAreas)
        val avoidHit = avoid.firstOrNull { text.contains(it) }
        if (avoidHit != null) {
            return AreaMatch(AreaMatchKind.AVOID, avoidHit)
        }

        val home = parseKeywords(settings.homeAreas)
        val homeHit = home.firstOrNull { text.contains(it) }
        if (homeHit != null && settings.goHomeMode) {
            return AreaMatch(AreaMatchKind.HOME, homeHit)
        }
        return AreaMatch()
    }

    private fun normalize(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace(Regex("""\p{Mn}+"""), "").lowercase()
    }
}

data class GoalProgress(
    val label: String,
    val current: Double,
    val target: Double
) {
    val fraction: Float get() = if (target <= 0.0) 0f else (current / target).toFloat().coerceIn(0f, 1f)
    val percent: Int get() = if (target <= 0.0) 0 else ((current / target) * 100.0).toInt().coerceAtLeast(0)
    val remaining: Double get() = (target - current).coerceAtLeast(0.0)
    val reached: Boolean get() = target > 0.0 && current >= target
}

data class GoalsSummary(
    val isGross: Boolean,
    val daily: GoalProgress,
    val weekly: GoalProgress,
    val monthly: GoalProgress
)

object GoalProgressCalculator {

    fun calculate(
        rides: List<RecordedRide>,
        settings: PricingSettings,
        today: LocalDate = LocalDate.now()
    ): GoalsSummary {
        val active = rides.filter { it.status != RideStatus.DISCARDED }
        val isGross = settings.goalMode == "gross"
        val valueOf: (RecordedRide) -> Double = { if (isGross) it.grossTotal else it.netProfit }

        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val monthStart = today.withDayOfMonth(1)

        var dailySum = 0.0
        var weeklySum = 0.0
        var monthlySum = 0.0

        for (r in active) {
            val d = runCatching { LocalDate.parse(r.rideDate.take(10)) }.getOrNull() ?: continue
            val v = valueOf(r)
            if (d == today) dailySum += v
            if (!d.isBefore(weekStart) && !d.isAfter(today)) weeklySum += v
            if (!d.isBefore(monthStart) && !d.isAfter(today)) monthlySum += v
        }

        return GoalsSummary(
            isGross = isGross,
            daily = GoalProgress("Meta diária", RideCalculator.roundMoney(dailySum), settings.dailyGoalAmount),
            weekly = GoalProgress("Meta semanal", RideCalculator.roundMoney(weeklySum), settings.weeklyGoalAmount),
            monthly = GoalProgress("Meta mensal", RideCalculator.roundMoney(monthlySum), settings.monthlyGoalAmount)
        )
    }
}

data class MaintenanceStatus(
    val item: MaintenanceItem,
    val currentOdoKm: Double,
    val nextDueKm: Double,
    val remainingKm: Double,
    val overdue: Boolean,
    val dueSoon: Boolean
)

object MaintenanceCalculator {

    fun currentOdometer(fuelLogs: List<FuelLog>, fallbackKm: Double): Double {
        val maxLog = fuelLogs.filter { !it.deleted && it.odometerKm > 0.0 }
            .maxOfOrNull { it.odometerKm } ?: 0.0
        return maxOf(maxLog, fallbackKm)
    }

    fun evaluate(items: List<MaintenanceItem>, currentOdoKm: Double): List<MaintenanceStatus> {
        if (currentOdoKm <= 0.0) {
            return items.map {
                MaintenanceStatus(
                    item = it,
                    currentOdoKm = 0.0,
                    nextDueKm = it.lastOdoKm + it.intervalKm,
                    remainingKm = it.intervalKm,
                    overdue = false,
                    dueSoon = false
                )
            }
        }
        return items.filter { it.intervalKm > 0.0 }.map { item ->
            val next = item.lastOdoKm + item.intervalKm
            val remaining = next - currentOdoKm
            MaintenanceStatus(
                item = item,
                currentOdoKm = currentOdoKm,
                nextDueKm = next,
                remainingKm = remaining,
                overdue = remaining <= 0.0,
                dueSoon = remaining > 0.0 && remaining <= 1000.0
            )
        }.sortedBy { it.remainingKm }
    }
}

data class HourBucket(
    val hour: Int,
    val offersCount: Int,
    val acceptedCount: Int,
    val greenCount: Int,
    val totalNet: Double,
    val totalKm: Double,
    val avgNetPerHour: Double?,
    val avgGrossPerKm: Double?
) {
    val greenPercent: Int get() = if (offersCount == 0) 0 else (greenCount * 100) / offersCount
}

object HourlyStatsCalculator {

    fun calculate(
        rides: List<RecordedRide>,
        offerLogs: List<OfferLogEntry>,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<HourBucket> {
        data class Acc(
            var offers: Int = 0,
            var accepted: Int = 0,
            var green: Int = 0,
            var netSum: Double = 0.0,
            var grossSum: Double = 0.0,
            var kmSum: Double = 0.0,
            var minSum: Double = 0.0
        )

        val map = mutableMapOf<Int, Acc>()

        for (log in offerLogs) {
            val h = Instant.ofEpochMilli(log.timestampMs).atZone(zone).hour
            val acc = map.getOrPut(h) { Acc() }
            acc.offers++
            if (log.accepted) acc.accepted++
            if (log.rating == TrafficRating.GREEN) acc.green++
            acc.netSum += log.netProfit
            acc.grossSum += log.grossFare
            acc.kmSum += log.totalKm
            acc.minSum += log.totalMinutes
        }

        // Caso alguma corrida registrada manualmente ainda não esteja em offer_logs, mantém o horário representado.
        val loggedFingerprints = offerLogs.map { "${it.timestampMs / 60_000}|${it.grossFare}" }.toSet()
        for (r in rides.filter { it.status != RideStatus.DISCARDED }) {
            val key = "${r.acceptedAtMs / 60_000}|${r.offeredFare}"
            if (key in loggedFingerprints) continue
            val h = Instant.ofEpochMilli(r.acceptedAtMs).atZone(zone).hour
            val acc = map.getOrPut(h) { Acc() }
            acc.offers++
            acc.accepted++
            if (r.rating == TrafficRating.GREEN) acc.green++
            acc.netSum += r.netProfit
            acc.grossSum += r.grossTotal
            acc.kmSum += r.totalKm
            acc.minSum += r.durationMinutes
        }

        return map.entries.map { (h, acc) ->
            val hours = acc.minSum / 60.0
            HourBucket(
                hour = h,
                offersCount = acc.offers,
                acceptedCount = acc.accepted,
                greenCount = acc.green,
                totalNet = RideCalculator.roundMoney(acc.netSum),
                totalKm = RideCalculator.roundMoney(acc.kmSum),
                avgNetPerHour = if (hours > 0.0) RideCalculator.roundMoney(acc.netSum / hours) else null,
                avgGrossPerKm = if (acc.kmSum > 0.0) RideCalculator.roundMoney(acc.grossSum / acc.kmSum) else null
            )
        }.sortedByDescending { it.avgNetPerHour ?: Double.NEGATIVE_INFINITY }
    }
}
