package com.rota.copiloto.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreEngineTest {

    private val defaultSettings = PricingSettings(
        fuelMethod = "estimate",
        consumptionKmPerL = 10.0,
        fuelPricePerL = 6.00, // R$ 0,60 / km
        maintenancePerKm = 0.20,
        tiresPerKm = 0.10, // total R$ 0,90 / km
        greenMinPerKm = 2.00,
        yellowMinPerKm = 1.40,
        greenMinPerHour = 40.0,
        yellowMinPerHour = 28.0,
        greenMinNetProfit = 10.0
    )

    @Test
    fun calculatesNetProfitAndGreenRating() {
        val offer = RideOffer(
            grossFare = 30.0,
            pickupKm = 1.5,
            tripKm = 8.5, // total 10 km -> cost R$ 9.00, net R$ 21.00
            pickupMinutes = 5.0,
            tripMinutes = 20.0 // 25 min -> R$ 50.40/h net
        )
        val eval = RideCalculator.evaluate(offer, defaultSettings)

        assertEquals(9.00, eval.totalCost, 0.01)
        assertEquals(21.00, eval.netProfit, 0.01)
        assertEquals(3.00, eval.grossPerKm!!, 0.01)
        assertEquals(2.10, eval.netPerKm!!, 0.01)
        assertEquals(TrafficRating.GREEN, eval.rating)
    }

    @Test
    fun flagsRedWhenNetProfitNegative() {
        val offer = RideOffer(
            grossFare = 8.0,
            pickupKm = 3.0,
            tripKm = 8.0, // 11 km -> cost R$ 9.90
            pickupMinutes = 8.0,
            tripMinutes = 18.0
        )
        val eval = RideCalculator.evaluate(offer, defaultSettings)

        assertTrue(eval.netProfit < 0)
        assertEquals(TrafficRating.RED, eval.rating)
    }

    @Test
    fun flagsYellowWhenBetweenThresholds() {
        val offer = RideOffer(
            grossFare = 18.0,
            pickupKm = 1.0,
            tripKm = 9.0, // 10 km -> R$ 1.80/km gross (between 1.40 and 2.00), net R$ 9.00
            pickupMinutes = 3.0,
            tripMinutes = 15.0 // 18 min -> R$ 30/h net
        )
        val eval = RideCalculator.evaluate(offer, defaultSettings)
        assertEquals(TrafficRating.YELLOW, eval.rating)
    }

    @Test
    fun parsesPortugueseTwoLegUberOffer() {
        val lines = listOf(
            "UberX",
            "Exclusivo",
            "R$ 24,50",
            "+R$ 3,00 dinâmico incluso",
            "1,8 km (5 min) até o embarque",
            "Rua das Palmeiras, 120 - Centro",
            "8,2 km (18 min) de viagem",
            "Av. Paulista, 1000 - Bela Vista",
            "Aceitar"
        )
        val parsed = UberOfferParser.parse(lines, nowMs = 1_000L)

        assertEquals(ScreenKind.OFFER, parsed.kind)
        assertNotNull(parsed.offer)
        val offer = parsed.offer!!
        assertEquals(24.50, offer.grossFare, 0.01)
        assertEquals("UberX", offer.category)
        assertEquals(1.8, offer.pickupKm, 0.01)
        assertEquals(8.2, offer.tripKm, 0.01)
        assertEquals(10.0, offer.totalKm, 0.01)
        assertEquals(23.0, offer.totalMinutes, 0.01)
        assertTrue(offer.destinationAddress.contains("Paulista"))
    }

    @Test
    fun parsesMetersCorrectly() {
        val lines = listOf(
            "Comfort",
            "R$ 19,00",
            "850 m (3 min)",
            "5,1 km (14 min)",
            "Aceitar"
        )
        val parsed = UberOfferParser.parse(lines, nowMs = 2_000L)
        assertEquals(ScreenKind.OFFER, parsed.kind)
        assertEquals(0.85, parsed.offer!!.pickupKm, 0.01)
        assertEquals(5.1, parsed.offer!!.tripKm, 0.01)
    }

    @Test
    fun lifecycleDetectsAcceptAndComplete() {
        val tracker = RideLifecycleTracker(
            acceptWindowMs = 45_000L,
            minTripDurationBeforeCompleteMs = 30_000L
        )

        val offerScreen = UberOfferParser.parse(
            listOf("UberX", "R$ 32,00", "1,2 km (4 min)", "9,8 km (22 min)", "Aceitar"),
            nowMs = 10_000L
        )
        val shownEvents = tracker.onScreenParsed(offerScreen, defaultSettings, nowMs = 10_000L)
        assertEquals(1, shownEvents.size)
        assertTrue(shownEvents[0] is TrackerEvent.OfferShown)

        val activeScreen = UberOfferParser.parse(
            listOf("Indo buscar João", "Navegar", "Confirmar chegada"),
            nowMs = 16_000L
        )
        val acceptEvents = tracker.onScreenParsed(activeScreen, defaultSettings, nowMs = 16_000L)
        assertEquals(1, acceptEvents.size)
        val accepted = acceptEvents[0] as TrackerEvent.RideAccepted
        assertEquals(32.00, accepted.ride.offeredFare, 0.01)
        assertEquals(RideStatus.ACCEPTED, accepted.ride.status)

        val idleScreen = UberOfferParser.parse(
            listOf("Você está online", "Buscando viagens"),
            nowMs = 60_000L
        )
        val completeEvents = tracker.onScreenParsed(idleScreen, defaultSettings, nowMs = 60_000L)
        assertEquals(1, completeEvents.size)
        val completed = completeEvents[0] as TrackerEvent.RideCompleted
        assertEquals(RideStatus.COMPLETED, completed.ride.status)
    }

    @Test
    fun lifecycleDetectsRefusedOffer() {
        val tracker = RideLifecycleTracker()
        val offerScreen = UberOfferParser.parse(
            listOf("UberX", "R$ 10,00", "2,0 km (6 min)", "6,0 km (18 min)", "Aceitar"),
            nowMs = 1_000L
        )
        tracker.onScreenParsed(offerScreen, defaultSettings, nowMs = 1_000L)

        val idleScreen = UberOfferParser.parse(
            listOf("Você está online", "Procurando viagens"),
            nowMs = 5_000L
        )
        val events = tracker.onScreenParsed(idleScreen, defaultSettings, nowMs = 5_000L)
        assertEquals(1, events.size)
        assertTrue(events[0] is TrackerEvent.OfferRefused)
    }

    @Test
    fun parsesPassengerRatingFromUberOffer() {
        val lines1 = listOf(
            "UberX",
            "R$ 22,40",
            "★ 4,87",
            "1,2 km (4 min)",
            "7,5 km (16 min)",
            "Aceitar"
        )
        val p1 = UberOfferParser.parse(lines1)
        assertEquals(4.87, p1.offer!!.passengerRating!!, 0.01)

        val lines2 = listOf(
            "Comfort",
            "R$ 30,00",
            "4,63 (42)",
            "1,0 km (3 min)",
            "10,0 km (20 min)",
            "Aceitar"
        )
        val p2 = UberOfferParser.parse(lines2)
        assertEquals(4.63, p2.offer!!.passengerRating!!, 0.01)
        val eval2 = RideCalculator.evaluate(p2.offer!!, defaultSettings)
        assertEquals(TrafficRating.RED, eval2.passengerRatingStatus)
    }

    @Test
    fun calculatesFuelConsumptionWeightedAndUsesLatestPrice() {
        val logs = listOf(
            FuelLog(
                id = "1",
                fillDate = "2026-12-01",
                filledAtMs = 1_000L,
                odometerKm = 50_000.0,
                liters = 30.0,
                pricePerLiter = 5.50,
                fullTank = true
            ),
            // Abastecimento parcial no meio: 10 L devem ser somados no próximo tanque cheio
            FuelLog(
                id = "2",
                fillDate = "2026-12-05",
                filledAtMs = 2_000L,
                odometerKm = 50_200.0,
                liters = 10.0,
                pricePerLiter = 5.79,
                fullTank = false
            ),
            // Tanque cheio: 500 km rodados usando 10 + 30 = 40 L => 12,50 km/L
            FuelLog(
                id = "3",
                fillDate = "2026-12-10",
                filledAtMs = 3_000L,
                odometerKm = 50_500.0,
                liters = 30.0,
                pricePerLiter = 6.19,
                fullTank = true
            ),
            // Abastecimento parcial mais recente: não fecha novo intervalo, mas ATUALIZA o preço/L!
            FuelLog(
                id = "4",
                fillDate = "2026-12-12",
                filledAtMs = 4_000L,
                odometerKm = 50_600.0,
                liters = 15.0,
                pricePerLiter = 6.49,
                fullTank = false
            )
        )

        val summary = FuelCalculator.summarize(logs)
        assertEquals(1, summary.validIntervals)
        assertEquals(12.50, summary.averageKmPerL!!, 0.01)
        assertEquals(12.50, summary.lastTankKmPerL!!, 0.01)
        assertEquals(6.49, summary.latestPricePerLiter!!, 0.001)

        val applied = FuelCalculator.applyToSettings(defaultSettings, summary)
        assertEquals(12.50, applied.consumptionKmPerL, 0.01)
        assertEquals(6.49, applied.fuelPricePerL, 0.001)
    }

    @Test
    fun matchesAvoidAndGoHomeAreas() {
        val cfg = defaultSettings.copy(
            avoidAreas = "Bairro Perigoso, Cracolandia",
            homeAreas = "Pinheiros, Vila Madalena",
            goHomeMode = true
        )
        val avoidOffer = RideOffer(
            grossFare = 45.0,
            pickupKm = 1.0,
            tripKm = 8.0,
            pickupMinutes = 3.0,
            tripMinutes = 15.0,
            destinationAddress = "Rua X - Cracolândia"
        )
        val avoidEval = RideCalculator.evaluate(avoidOffer, cfg)
        assertEquals(AreaMatchKind.AVOID, avoidEval.areaMatch.kind)
        assertEquals(TrafficRating.RED, avoidEval.rating)

        val homeOffer = RideOffer(
            grossFare = 28.0,
            pickupKm = 1.0,
            tripKm = 8.0,
            pickupMinutes = 3.0,
            tripMinutes = 15.0,
            destinationAddress = "Av. Faria Lima - Pinheiros"
        )
        val homeEval = RideCalculator.evaluate(homeOffer, cfg)
        assertEquals(AreaMatchKind.HOME, homeEval.areaMatch.kind)
    }

    @Test
    fun computesGoalsMaintenanceAndHourlyStats() {
        val today = java.time.LocalDate.of(2026, 12, 29)
        val rides = listOf(
            RecordedRide(
                rideDate = "2026-12-29",
                acceptedAtMs = java.time.LocalDateTime.of(2026, 12, 29, 8, 15)
                    .atZone(java.time.ZoneId.of("UTC")).toInstant().toEpochMilli(),
                offeredFare = 120.0,
                finalFare = 120.0,
                totalKm = 30.0,
                durationMinutes = 60.0,
                netProfit = 90.0,
                rating = TrafficRating.GREEN
            ),
            RecordedRide(
                rideDate = "2026-12-28",
                acceptedAtMs = java.time.LocalDateTime.of(2026, 12, 28, 18, 10)
                    .atZone(java.time.ZoneId.of("UTC")).toInstant().toEpochMilli(),
                offeredFare = 80.0,
                finalFare = 80.0,
                totalKm = 25.0,
                durationMinutes = 60.0,
                netProfit = 50.0,
                rating = TrafficRating.YELLOW
            )
        )
        val cfg = defaultSettings.copy(
            goalMode = "net",
            dailyGoalAmount = 200.0,
            weeklyGoalAmount = 500.0,
            monthlyGoalAmount = 2000.0
        )
        val goals = GoalProgressCalculator.calculate(rides, cfg, today)
        assertEquals(90.0, goals.daily.current, 0.01)
        assertEquals(140.0, goals.weekly.current, 0.01)
        assertEquals(140.0, goals.monthly.current, 0.01)

        val maint = MaintenanceCalculator.evaluate(
            listOf(
                MaintenanceItem(name = "Troca de óleo", intervalKm = 10_000.0, lastOdoKm = 40_000.0),
                MaintenanceItem(name = "Rodízio", intervalKm = 10_000.0, lastOdoKm = 39_000.0)
            ),
            currentOdoKm = 49_500.0
        )
        assertTrue(maint[0].overdue) // 39k + 10k = 49k < 49.5k
        assertTrue(maint[1].dueSoon) // 40k + 10k = 50k (500km left)

        val buckets = HourlyStatsCalculator.calculate(rides, emptyList(), java.time.ZoneId.of("UTC"))
        assertEquals(8, buckets.first().hour)
        assertEquals(90.0, buckets.first().avgNetPerHour!!, 0.01)
    }

    @Test
    fun comparesSemanticVersionsProperly() {
        assertTrue(VersionCheck.isNewer("v0.2.1", "0.2.0"))
        assertTrue(VersionCheck.isNewer("v1.0.0", "0.9.9"))
        assertTrue(!VersionCheck.isNewer("v0.2.0", "0.2.0"))
        assertTrue(!VersionCheck.isNewer("v0.1.9", "0.2.0"))
    }

    @Test
    fun rapidRefuseThenNewOfferThenAcceptRecordsSecondRide() {
        val tracker = RideLifecycleTracker()
        val offerA = UberOfferParser.parse(
            listOf("UberX", "R$ 12,00", "2,0 km (6 min)", "6,0 km (18 min)", "Aceitar"),
            nowMs = 1_000L
        )
        val offerB = UberOfferParser.parse(
            listOf("UberX", "R$ 29,00", "1,0 km (3 min)", "8,0 km (17 min)", "Aceitar"),
            nowMs = 2_500L
        )
        val activeB = UberOfferParser.parse(
            listOf("Indo buscar Maria", "Confirmar chegada"),
            nowMs = 4_000L
        )

        val e1 = tracker.onScreenParsed(offerA, defaultSettings, nowMs = 1_000L)
        assertTrue(e1.any { it is TrackerEvent.OfferShown })

        val e2 = tracker.onScreenParsed(offerB, defaultSettings, nowMs = 2_500L)
        assertTrue(e2.any { it is TrackerEvent.OfferRefused })
        assertTrue(e2.any { it is TrackerEvent.OfferShown })

        val e3 = tracker.onScreenParsed(activeB, defaultSettings, nowMs = 4_000L)
        val accepted = e3.filterIsInstance<TrackerEvent.RideAccepted>().single()
        assertEquals(29.00, accepted.ride.offeredFare, 0.01)
    }

    @Test
    fun sameOfferReappearingAfterRefuseShowsAgainImmediately() {
        val tracker = RideLifecycleTracker(offerDedupCooldownMs = 20_000L)
        val offer = UberOfferParser.parse(
            listOf("UberX", "R$ 20,00", "1,0 km (4 min)", "7,0 km (16 min)", "Aceitar"),
            nowMs = 1_000L
        )
        val idle = UberOfferParser.parse(listOf("Você está online", "Buscando viagens"), nowMs = 3_000L)

        assertEquals(1, tracker.onScreenParsed(offer, defaultSettings, nowMs = 1_000L).size)
        assertTrue(tracker.onScreenParsed(idle, defaultSettings, nowMs = 3_000L).any { it is TrackerEvent.OfferRefused })
        val secondShow = tracker.onScreenParsed(offer, defaultSettings, nowMs = 5_000L)
        assertTrue(secondShow.any { it is TrackerEvent.OfferShown })
    }

    @Test
    fun parsesRealUberDriverPortugueseCaptures() {
        // Log real 1: "Tenho interesse" + NBSP + "Est. de R$1,10/km" + "km75" no endereço
        val offer1 = UberOfferParser.parse(
            listOf(
                "UberX",
                "R\$\u00A06,81",
                "Est. de R\$1,10/km",
                "4,90 (1782)",
                "Verificado",
                "+10% de ganhos Uber Pro",
                "5 min (1.7\u00A0km)",
                "Avenida Getúlio Vargas, Aparecida, Aparecida",
                "5 minutos (4.5\u00A0km)",
                "Saída Rodovia Pres. Dutra, km75, Itaguaçu, Aparecida",
                "Tenho interesse"
            ),
            nowMs = 1_000L
        )
        assertEquals(ScreenKind.OFFER, offer1.kind)
        val o1 = offer1.offer!!
        assertEquals(6.81, o1.grossFare, 0.01)
        assertEquals(4.90, o1.passengerRating!!, 0.01)
        assertEquals(1.7, o1.pickupKm, 0.01)
        assertEquals(4.5, o1.tripKm, 0.01)
        assertEquals(5.0, o1.pickupMinutes, 0.01)
        assertEquals(5.0, o1.tripMinutes, 0.01)
        assertTrue(o1.pickupAddress.contains("Getúlio Vargas"))
        assertTrue(o1.destinationAddress.contains("Dutra"))

        // Log real 2: com badge "+R$ 2,75" flutuante e "R. Rangel Pestana, 194"
        val offer2 = UberOfferParser.parse(
            listOf(
                "+R\$\u00A02,75",
                "UberX",
                "R\$\u00A012,01",
                "Est. de R\$1,13/km",
                "4,98 (358)",
                "Verificado",
                "+10% de ganhos Uber Pro",
                "5 min (1.5\u00A0km)",
                "Rua Maestro Barreto, Aparecida, Aparecida",
                "12 minutos (9.1\u00A0km)",
                "R. Rangel Pestana, 194, Centro, Guaratinguetá",
                "Tenho interesse"
            ),
            nowMs = 2_000L
        )
        assertEquals(ScreenKind.OFFER, offer2.kind)
        val o2 = offer2.offer!!
        assertEquals(12.01, o2.grossFare, 0.01)
        assertEquals(4.98, o2.passengerRating!!, 0.01)
        assertEquals(1.5, o2.pickupKm, 0.01)
        assertEquals(9.1, o2.tripKm, 0.01)
        assertEquals(12.0, o2.tripMinutes, 0.01)
        assertTrue(o2.destinationAddress.contains("Rangel Pestana"))

        // Log real 3: tela inicial online ("Não é possível ficar offline" / "Radar de Viagens")
        val idle = UberOfferParser.parse(
            listOf("Página inicial", "Pesquisar locais", "Radar de Viagens", "0", "Não é possível ficar offline", "Recomendado para você"),
            nowMs = 3_000L
        )
        assertEquals(ScreenKind.ONLINE_IDLE, idle.kind)
    }
}
