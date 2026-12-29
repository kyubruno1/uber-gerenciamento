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

    // Normaliza NBSP (\u00A0) e espaços finos usados pela Uber ("R$\u00A012,01", "1.7\u00A0km").
    private val whitespaceRegex = Regex("""[\u00A0\u2007\u202F\s]+""")
    private val currencyRegex = Regex("""(?<![+\-])R\$\s*(\d{1,3}(?:\.\d{3})*|\d+)(?:,(\d{2}))?""")
    private val anyCurrencyRegex = Regex("""R\$\s*(\d{1,3}(?:\.\d{3})*|\d+)(?:,(\d{2}))?""")
    private val perKmRateRegex = Regex("""/\s*km\b|\best\.\s*de\b""", RegexOption.IGNORE_CASE)

    // Padrão real do Uber Driver BR: "5 min (1.7 km)", "12 minutos (9.1 km)", "3 min (850 m)"
    private val legMinFirstRegex = Regex(
        """(\d+)\s*min(?:utos?)?\s*\(\s*(\d+(?:[.,]\d+)?)\s*(km|m)\s*\)""",
        RegexOption.IGNORE_CASE
    )
    // Padrão alternativo: "1,8 km (5 min)" ou "850 m (3 min)"
    private val legKmFirstRegex = Regex(
        """(\d+(?:[.,]\d+)?)\s*(km|m)\s*\(\s*(\d+)\s*min(?:utos?)?\s*\)""",
        RegexOption.IGNORE_CASE
    )
    // Padrão longo: "1 h 10 min (42,3 km)"
    private val legHourMinRegex = Regex(
        """(\d+)\s*h(?:oras?|rs?)?\s*(\d+)?\s*(?:min(?:utos?)?)?\s*\(\s*(\d+(?:[.,]\d+)?)\s*(km|m)\s*\)""",
        RegexOption.IGNORE_CASE
    )

    private val distanceKmRegex = Regex("""(?<!\w)(\d+(?:[.,]\d+)?)\s*km\b""", RegexOption.IGNORE_CASE)
    private val distanceMetersRegex = Regex("""(?<!\w)(\d{2,4})\s*m\b(?!in)""", RegexOption.IGNORE_CASE)
    private val durationHourMinRegex = Regex("""(\d+)\s*h(?:oras?|rs?)?\s*(\d+)?\s*(?:min|m)?""", RegexOption.IGNORE_CASE)
    private val durationMinRegex = Regex("""(\d+)\s*min(?:utos?)?\b""", RegexOption.IGNORE_CASE)

    private val starRatingRegex = Regex("""[★⭐]\s*([3-5][.,]\d{1,2})\b""")
    private val labeledRatingRegex = Regex("""(?:nota|avalia[cç][aã]o|rating)\s*[:\-]?\s*([3-5][.,]\d{1,2})\b""", RegexOption.IGNORE_CASE)
    private val standaloneRatingRegex = Regex("""^([3-5][.,]\d{2})$""")
    private val ratingWithMetaRegex = Regex("""\b([3-5][.,]\d{2})\s*(?:\(\d+\)|·|•|verificad|estrel)""", RegexOption.IGNORE_CASE)

    private val offerKeywords = listOf(
        "aceitar",
        "selecionar",
        "tenho interesse",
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
        "dropoff"
    )

    // Padrões REAIS da tela inicial online do Uber Driver no Brasil:
    // "Página inicial | Pesquisar locais | Não é possível ficar offline | Recomendado para você"
    // "FICAR OFFLINE | Radar de Viagens"
    private val onlineIdleKeywords = listOf(
        "voce esta online",
        "procurando viagens",
        "buscando viagens",
        "encontrando viagens",
        "voce esta offline",
        "nao e possivel ficar offline",
        "ficar offline",
        "pesquisar locais",
        "recomendado para voce",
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
        "tenho interesse",
        "exclusiv",
        "uberx",
        "uber pro",
        "comfort",
        "black",
        "flash",
        "moto",
        "verificado",
        "est. de",
        "/km",
        "★",
        "dinamic",
        "parada",
        "passageiro",
        "pagamento",
        "dinheiro",
        "cartao",
        "ganhos"
    )

    private data class Leg(val minutes: Double, val km: Double, val lineIndex: Int)

    fun parse(lines: List<String>, nowMs: Long = System.currentTimeMillis()): ParsedScreen {
        val cleaned = lines
            .map { it.replace(whitespaceRegex, " ").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (cleaned.isEmpty()) return ParsedScreen(ScreenKind.OTHER)

        val joined = cleaned.joinToString("\n")
        val normalized = normalize(joined)

        val hasOfferKeyword = offerKeywords.any { normalized.contains(it) }
        val hasActiveKeyword = activeTripKeywords.any { normalized.contains(it) }
        val hasIdleKeyword = onlineIdleKeywords.any { normalized.contains(it) }

        val mainFare = extractMainFare(cleaned)
        val pairedLegs = extractPairedLegs(cleaned)

        val (pickupKm, tripKm, pickupMin, tripMin) = if (pairedLegs.isNotEmpty()) {
            when (pairedLegs.size) {
                1 -> Quad(0.0, pairedLegs[0].km, 0.0, pairedLegs[0].minutes)
                else -> Quad(pairedLegs[0].km, pairedLegs[1].km, pairedLegs[0].minutes, pairedLegs[1].minutes)
            }
        } else {
            val distances = extractDistancesFallback(cleaned)
            val durations = extractDurationsFallback(cleaned)
            val (pKm, tKm) = splitLegs(distances)
            val (pMin, tMin) = splitLegs(durations)
            Quad(pKm, tKm, pMin, tMin)
        }

        // Prioriza oferta quando há sinal de oferta + valor + (distância ou tempo).
        val looksLikeOffer = mainFare != null &&
            (hasOfferKeyword || (pairedLegs.isNotEmpty() && !hasActiveKeyword)) &&
            (pickupKm + tripKm > 0.0 || pickupMin + tripMin > 0.0)

        if (looksLikeOffer) {
            val category = extractCategory(cleaned)
            val passengerRating = extractPassengerRating(cleaned)
            val (pickupAddress, destinationAddress) = extractAddresses(cleaned, pairedLegs)
            val fingerprint = buildFingerprint(
                fare = mainFare!!,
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

        if (hasActiveKeyword && !hasIdleKeyword) {
            return ParsedScreen(ScreenKind.ACTIVE_TRIP, detectedFareHint = mainFare)
        }

        if (hasIdleKeyword) {
            return ParsedScreen(ScreenKind.ONLINE_IDLE, detectedFareHint = mainFare)
        }

        return ParsedScreen(ScreenKind.OTHER, detectedFareHint = mainFare)
    }

    private data class Quad(val pKm: Double, val tKm: Double, val pMin: Double, val tMin: Double)

    private fun extractMainFare(lines: List<String>): Double? {
        val primaryCandidates = mutableListOf<Double>()
        val fallbackCandidates = mutableListOf<Double>()

        for (line in lines) {
            // Ignora linhas de taxa por km ("Est. de R$1,10/km")!
            if (perKmRateRegex.containsMatchIn(line)) continue

            val norm = normalize(line)
            val isBonusOnly = line.trimStart().startsWith("+") ||
                norm.contains("dinamic") ||
                norm.contains("adicional") ||
                norm.contains("gorjeta") ||
                norm.contains("uber pro")
            val matches = (if (isBonusOnly) anyCurrencyRegex else currencyRegex).findAll(line)
            for (m in matches) {
                val value = parseBrCurrency(m.groupValues[1], m.groupValues[2]) ?: continue
                if (value in 3.0..1500.0) {
                    if (isBonusOnly) fallbackCandidates.add(value) else primaryCandidates.add(value)
                }
            }
        }

        return primaryCandidates.firstOrNull() ?: fallbackCandidates.maxOrNull()
    }

    private fun parseBrCurrency(intPart: String, decPart: String): Double? {
        val cleanInt = intPart.replace(".", "")
        val normalized = if (decPart.isNotEmpty()) "$cleanInt.$decPart" else cleanInt
        return normalized.toDoubleOrNull()
    }

    private fun parseDistanceValue(raw: String, unit: String): Double? {
        val v = raw.replace(",", ".").toDoubleOrNull() ?: return null
        val km = if (unit.equals("m", ignoreCase = true)) v / 1000.0 else v
        return if (km in 0.05..500.0) RideCalculator.roundMoney(km) else null
    }

    /**
     * Extrai pares exatos (minutos, km) na mesma linha — evita confundir "km75" de rodovia
     * ou "R$1,10/km" com a distância real da corrida.
     */
    private fun extractPairedLegs(lines: List<String>): List<Leg> {
        val legs = mutableListOf<Leg>()
        for ((idx, line) in lines.withIndex()) {
            if (perKmRateRegex.containsMatchIn(line)) continue

            val hm = legHourMinRegex.find(line)
            if (hm != null) {
                val h = hm.groupValues[1].toDoubleOrNull() ?: 0.0
                val m = hm.groupValues[2].toDoubleOrNull() ?: 0.0
                val km = parseDistanceValue(hm.groupValues[3], hm.groupValues[4])
                if (km != null) {
                    legs.add(Leg(minutes = h * 60.0 + m, km = km, lineIndex = idx))
                    continue
                }
            }

            val mf = legMinFirstRegex.find(line)
            if (mf != null) {
                val mins = mf.groupValues[1].toDoubleOrNull()
                val km = parseDistanceValue(mf.groupValues[2], mf.groupValues[3])
                if (mins != null && mins in 1.0..600.0 && km != null) {
                    legs.add(Leg(minutes = mins, km = km, lineIndex = idx))
                    continue
                }
            }

            val kf = legKmFirstRegex.find(line)
            if (kf != null) {
                val km = parseDistanceValue(kf.groupValues[1], kf.groupValues[2])
                val mins = kf.groupValues[3].toDoubleOrNull()
                if (mins != null && mins in 1.0..600.0 && km != null) {
                    legs.add(Leg(minutes = mins, km = km, lineIndex = idx))
                }
            }
        }
        return legs.take(2)
    }

    private fun extractDistancesFallback(lines: List<String>): List<Double> {
        val result = mutableListOf<Double>()
        for (line in lines) {
            if (perKmRateRegex.containsMatchIn(line)) continue
            val norm = normalize(line)
            // Ignora rodovias com "km 75" / "km75" dentro de endereço.
            if (norm.contains("rodovia") || norm.contains("rod.")) continue

            distanceKmRegex.findAll(line).forEach { m ->
                parseDistanceValue(m.groupValues[1], "km")?.let { result.add(it) }
            }
            distanceMetersRegex.findAll(line).forEach { m ->
                parseDistanceValue(m.groupValues[1], "m")?.let { result.add(it) }
            }
        }
        return result.take(2)
    }

    private fun extractDurationsFallback(lines: List<String>): List<Double> {
        val result = mutableListOf<Double>()
        for (line in lines) {
            var consumedHourLine = false
            durationHourMinRegex.findAll(line).forEach { m ->
                val hours = m.groupValues[1].toDoubleOrNull() ?: return@forEach
                val mins = m.groupValues[2].toDoubleOrNull() ?: 0.0
                val total = hours * 60.0 + mins
                if (total in 1.0..600.0) {
                    result.add(total)
                    consumedHourLine = true
                }
            }
            if (!consumedHourLine) {
                durationMinRegex.findAll(line).forEach { m ->
                    val mins = m.groupValues[1].toDoubleOrNull() ?: return@forEach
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
            val found = categories.firstOrNull { cat -> line.contains(cat, ignoreCase = true) }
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
            ratingWithMetaRegex.find(line)?.groupValues?.get(1)?.let { raw ->
                val v = raw.replace(",", ".").toDoubleOrNull()
                if (v != null && v in 3.0..5.0) return RideCalculator.roundMoney(v)
            }
        }
        for (line in lines) {
            standaloneRatingRegex.find(line.trim())?.groupValues?.get(1)?.let { raw ->
                val v = raw.replace(",", ".").toDoubleOrNull()
                if (v != null && v in 3.0..5.0) return RideCalculator.roundMoney(v)
            }
        }
        return null
    }

    private fun extractAddresses(lines: List<String>, pairedLegs: List<Leg>): Pair<String, String> {
        // Prioridade máxima: no layout real da Uber, o endereço vem imediatamente após "X min (Y km)".
        if (pairedLegs.isNotEmpty()) {
            val fromLegs = pairedLegs.mapNotNull { leg ->
                val next = lines.getOrNull(leg.lineIndex + 1)?.trim().orEmpty()
                if (isPlausibleAddress(next)) next else null
            }
            if (fromLegs.size >= 2) return fromLegs[0] to fromLegs[1]
            if (fromLegs.size == 1) return fromLegs[0] to ""
        }

        // Fallback por padrão textual brasileiro (inclui "R. ", "Rua ", "Av. ", "Rodovia ", vírgula).
        val fallback = lines.filter { line ->
            val norm = normalize(line)
            val looksStreet = norm.startsWith("r. ") || norm.contains(" r. ") ||
                norm.contains("rua ") || norm.contains("av ") || norm.contains("av.") ||
                norm.contains("avenida") || norm.contains("estrada") || norm.contains("travessa") ||
                norm.contains("praca") || norm.contains("alameda") || norm.contains("rod.") ||
                norm.contains("rodovia") || norm.contains("saida ")
            looksStreet && isPlausibleAddress(line)
        }.take(2)
        return fallback.getOrElse(0) { "" } to fallback.getOrElse(1) { "" }
    }

    private fun isPlausibleAddress(line: String): Boolean {
        if (line.length !in 8..110) return false
        val norm = normalize(line)
        return addressNoise.none { norm.contains(it) }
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
        val destKey = normalize(destination).take(28)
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
