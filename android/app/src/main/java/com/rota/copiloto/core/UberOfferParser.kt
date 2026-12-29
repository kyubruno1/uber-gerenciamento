package com.rota.copiloto.core

import java.text.Normalizer
import kotlin.math.abs

enum class ScreenKind {
    OFFER,
    ACTIVE_TRIP,
    ONLINE_IDLE,
    OTHER
}

data class ParsedScreen(
    val kind: ScreenKind,
    val offer: RideOffer? = null,
    val detectedFareHint: Double? = null
)

object UberOfferParser {

    private val currencyRegex = Regex("""(?<![+\-])R\$\s*(\d{1,3}(?:\.\d{3})*|\d+)(?:,(\d{2}))?""")
    private val anyCurrencyRegex = Regex("""R\$\s*(\d{1,3}(?:\.\d{3})*|\d+)(?:,(\d{2}))?""")
    private val distanceKmRegex = Regex("""(\d+(?:[.,]\d+)?)\s*km\b""", RegexOption.IGNORE_CASE)
    private val distanceMetersRegex = Regex("""(\d{2,4})\s*m\b(?!in)""", RegexOption.IGNORE_CASE)
    private val durationHourMinRegex = Regex("""(\d+)\s*h(?:oras?|rs?)?\s*(\d+)?\s*(?:min|m)?""", RegexOption.IGNORE_CASE)
    private val durationMinRegex = Regex("""(\d+)\s*min(?:utos?)?\b""", RegexOption.IGNORE_CASE)
    private val starRatingRegex = Regex("""[★⭐]\s*([3-5][.,]\d{1,2})\b""")
    private val labeledRatingRegex = Regex("""(?:nota|avalia[cç][aã]o|rating)\s*[:\-]?\s*([3-5][.,]\d{1,2})\b""", RegexOption.IGNORE_CASE)
    private val standaloneRatingRegex = Regex("""^([3-5][.,]\d{2})$""")

    private val offerKeywords = listOf(
        "aceitar",
        "selecionar",
        "radar de viagens",
        "exclusivo",
        "exclusiva",
        "match",
        "accept",
        "tap to accept",
        "trip radar",
        "exclusive"
    )

    private val activeTripKeywords = listOf(
        "indo buscar",
        "a caminho do passageiro",
        "a caminho",
        "chegando",
        "iniciar viagem",
        "iniciar uber",
        "deslize para iniciar",
        "concluir viagem",
        "encerrar viagem",
        "deslize para concluir",
        "confirmar chegada",
        "em viagem",
        "aguardando passageiro",
        "picking up",
        "heading to",
        "start uber",
        "start trip",
        "complete trip",
        "drop off",
        "dropoff",
        "navegar"
    )

    private val onlineIdleKeywords = listOf(
        "voce esta online",
        "procurando viagens",
        "buscando viagens",
        "encontrando viagens",
        "voce esta offline",
        "you re online",
        "you're online",
        "finding trips",
        "looking for trips",
        "you're offline",
        "ficar online",
        "go online"
    )

    private val categories = listOf(
        "UberX",
        "Uber Moto",
        "Uber Flash",
        "Uber Bag",
        "Uber Pet",
        "Uber Green",
        "Uber Black",
        "Comfort",
        "Black",
        "Prioridade",
        "Priority",
        "Flash",
        "Moto",
        "Pool",
        "Taxi"
    )

    private val addressNoise = listOf(
        "r$",
        "aceitar",
        "selecionar",
        "radar",
        "exclusiv",
        "min",
        "km",
        "uber",
        "comfort",
        "black",
        "flash",
        "moto",
        "nota",
        "★",
        "dinamic",
        "parada",
        "passageiro",
        "pagamento",
        "dinheiro",
        "cartao",
        "verificado"
    )

    fun parse(lines: List<String>, nowMs: Long = System.currentTimeMillis()): ParsedScreen {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return ParsedScreen(ScreenKind.OTHER)

        val joined = cleaned.joinToString("\n")
        val normalized = normalize(joined)

        val hasOfferKeyword = offerKeywords.any { normalized.contains(it) }
        val hasActiveKeyword = activeTripKeywords.any { normalized.contains(it) }
        val hasIdleKeyword = onlineIdleKeywords.any { normalized.contains(it) }

        val mainFare = extractMainFare(cleaned)
        val distances = extractDistances(cleaned)
        val durations = extractDurations(cleaned)

        // Prioriza oferta quando há botão/sinal de oferta + valor + (distância ou tempo).
        if (mainFare != null && (hasOfferKeyword || (distances.isNotEmpty() && durations.isNotEmpty() && !hasActiveKeyword))) {
            val (pickupKm, tripKm) = splitLegs(distances)
            val (pickupMin, tripMin) = splitLegs(durations)

            if (pickupKm + tripKm > 0.0 || pickupMin + tripMin > 0.0) {
                val category = extractCategory(cleaned)
                val passengerRating = extractPassengerRating(cleaned)
                val addresses = extractAddresses(cleaned)
                val pickupAddress = addresses.getOrElse(0) { "" }
                val destinationAddress = addresses.getOrElse(1) { "" }
                val fingerprint = buildFingerprint(
                    fare = mainFare,
                    pickupKm = pickupKm,
                    tripKm = tripKm,
                    pickupMin = pickupMin,
                    tripMin = tripMin,
                    category = category,
                    destination = destinationAddress
                )

                val offer = RideOffer(
                    sourceApp = "uber",
                    grossFare = mainFare,
                    pickupKm = pickupKm,
                    tripKm = tripKm,
                    pickupMinutes = pickupMin,
                    tripMinutes = tripMin,
                    category = category,
                    pickupAddress = pickupAddress,
                    destinationAddress = destinationAddress,
                    passengerRating = passengerRating,
                    timestampMs = nowMs,
                    fingerprint = fingerprint,
                    rawSnippet = cleaned.take(16).joinToString(" | ")
                )
                return ParsedScreen(ScreenKind.OFFER, offer = offer, detectedFareHint = mainFare)
            }
        }

        if (hasActiveKeyword && !hasIdleKeyword) {
            return ParsedScreen(ScreenKind.ACTIVE_TRIP, detectedFareHint = mainFare)
        }

        if (hasIdleKeyword) {
            return ParsedScreen(ScreenKind.ONLINE_IDLE, detectedFareHint = mainFare)
        }

        return ParsedScreen(ScreenKind.OTHER, detectedFareHint = mainFare)
    }

    private fun extractMainFare(lines: List<String>): Double? {
        val primaryCandidates = mutableListOf<Double>()
        val fallbackCandidates = mutableListOf<Double>()

        for (line in lines) {
            // Ignora pequenos adicionais tipo "+R$ 3,50" se houver tarifa principal.
            val norm = normalize(line)
            val isBonusOnly = line.contains("+") || norm.contains("dinamic") || norm.contains("adicional") || norm.contains("gorjeta")
            val matches = (if (isBonusOnly) anyCurrencyRegex else currencyRegex).findAll(line)
            for (m in matches) {
                val value = parseBrCurrency(m.groupValues[1], m.groupValues[2]) ?: continue
                if (value in 3.0..1500.0) {
                    if (isBonusOnly) fallbackCandidates.add(value) else primaryCandidates.add(value)
                }
            }
        }

        return primaryCandidates.maxOrNull() ?: fallbackCandidates.maxOrNull()
    }

    private fun parseBrCurrency(intPart: String, decPart: String): Double? {
        val cleanInt = intPart.replace(".", "")
        val normalized = if (decPart.isNotEmpty()) "$cleanInt.$decPart" else cleanInt
        return normalized.toDoubleOrNull()
    }

    private fun extractDistances(lines: List<String>): List<Double> {
        val result = mutableListOf<Double>()
        for (line in lines) {
            val kmMatches = distanceKmRegex.findAll(line)
            for (m in kmMatches) {
                val v = m.groupValues[1].replace(",", ".").toDoubleOrNull()
                if (v != null && v in 0.1..500.0) {
                    result.add(RideCalculator.roundMoney(v))
                }
            }
            val mMatches = distanceMetersRegex.findAll(line)
            for (m in mMatches) {
                val v = m.groupValues[1].toDoubleOrNull()
                if (v != null && v in 50.0..5000.0) {
                    result.add(RideCalculator.roundMoney(v / 1000.0))
                }
            }
        }
        return result.take(2)
    }

    private fun extractDurations(lines: List<String>): List<Double> {
        val result = mutableListOf<Double>()
        for (line in lines) {
            var consumedHourLine = false
            val hMatches = durationHourMinRegex.findAll(line)
            for (m in hMatches) {
                val hours = m.groupValues[1].toDoubleOrNull() ?: continue
                val mins = m.groupValues[2].toDoubleOrNull() ?: 0.0
                val total = hours * 60.0 + mins
                if (total in 1.0..600.0) {
                    result.add(total)
                    consumedHourLine = true
                }
            }
            if (!consumedHourLine) {
                val mMatches = durationMinRegex.findAll(line)
                for (m in mMatches) {
                    val mins = m.groupValues[1].toDoubleOrNull() ?: continue
                    if (mins in 1.0..600.0) {
                        result.add(mins)
                    }
                }
            }
        }
        return result.take(2)
    }

    private fun splitLegs(values: List<Double>): Pair<Double, Double> {
        return when {
            values.isEmpty() -> 0.0 to 0.0
            values.size == 1 -> 0.0 to values[0]
            else -> values[0] to values[1]
        }
    }

    private fun extractCategory(lines: List<String>): String {
        for (line in lines) {
            val found = categories.firstOrNull { cat ->
                line.contains(cat, ignoreCase = true)
            }
            if (found != null) return found
        }
        return "Uber"
    }

    private fun extractPassengerRating(lines: List<String>): Double? {
        for (line in lines) {
            starRatingRegex.find(line)?.groupValues?.get(1)?.let { raw ->
                val v = raw.replace(",", ".").toDoubleOrNull()
                if (v != null && v in 3.0..5.0) return RideCalculator.roundMoney(v)
            }
            labeledRatingRegex.find(line)?.groupValues?.get(1)?.let { raw ->
                val v = raw.replace(",", ".").toDoubleOrNull()
                if (v != null && v in 3.0..5.0) return RideCalculator.roundMoney(v)
            }
        }
        for (line in lines) {
            val trimmed = line.trim()
            standaloneRatingRegex.find(trimmed)?.groupValues?.get(1)?.let { raw ->
                val v = raw.replace(",", ".").toDoubleOrNull()
                if (v != null && v in 3.0..5.0) return RideCalculator.roundMoney(v)
            }
            // Padrão Uber comum: "4,89 (120)" ou "4.91 · Verificado"
            val ratingWithMeta = Regex("""\b([3-5][.,]\d{2})\s*(?:\(\d+\)|·|•|verificad|estrel)""", RegexOption.IGNORE_CASE)
                .find(trimmed)?.groupValues?.get(1)
            if (ratingWithMeta != null) {
                val v = ratingWithMeta.replace(",", ".").toDoubleOrNull()
                if (v != null && v in 3.0..5.0) return RideCalculator.roundMoney(v)
            }
        }
        return null
    }

    private fun extractAddresses(lines: List<String>): List<String> {
        return lines.filter { line ->
            if (line.length !in 10..90) return@filter false
            val norm = normalize(line)
            val looksLikeAddress = norm.contains("rua ") || norm.contains("av ") || norm.contains("av.") ||
                norm.contains("avenida") || norm.contains("estrada") || norm.contains("travessa") ||
                norm.contains("praca") || norm.contains("alameda") || norm.contains("rod.") ||
                norm.contains("rodovia") || line.contains(",")
            looksLikeAddress && addressNoise.none { noise ->
                val isShortToken = noise == "km" || noise == "min"
                if (isShortToken) Regex("""\b$noise\b""").containsMatchIn(norm) else norm.contains(noise)
            }
        }.take(2)
    }

    private fun buildFingerprint(
        fare: Double,
        pickupKm: Double,
        tripKm: Double,
        pickupMin: Double,
        tripMin: Double,
        category: String,
        destination: String
    ): String {
        val destKey = normalize(destination).take(24)
        return "%s|%.2f|%.2f|%.2f|%.0f|%.0f|%s".format(
            normalize(category),
            abs(fare),
            pickupKm,
            tripKm,
            pickupMin,
            tripMin,
            destKey
        )
    }

    private fun normalize(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace(Regex("""\p{Mn}+"""), "").lowercase()
    }
}
