package com.assistentedecorridas.app.parser

import com.assistentedecorridas.app.domain.DetectionSource
import com.assistentedecorridas.app.domain.FieldConfidence
import com.assistentedecorridas.app.domain.ParseResult
import com.assistentedecorridas.app.domain.RideRequestCard
import java.util.Locale

/**
 * Parser estrutural e semântico para cartões de solicitação do Uber Driver.
 * Rejeita tela inicial, mapa de preço dinâmico, oportunidades, missões e notificações comuns.
 * Nunca inventa campos ausentes.
 */
class RideCardParser {

    companion object {
        private val KNOWN_CATEGORIES = listOf(
            "UberX VIP",
            "UberX",
            "Uber Comfort",
            "Comfort",
            "Uber Black",
            "Black",
            "Uber Bag",
            "Uber Moto",
            "Moto",
            "Uber Flash",
            "Flash",
            "Uber Prioridade",
            "Prioridade",
            "Uber Select",
            "Select",
            "Uber Pet",
            "Uber Taxi",
            "Táxi"
        )

        private val HOME_OR_NON_CARD_MARKERS = listOf(
            "você está online",
            "voce esta online",
            "procurando viagens",
            "procurando solicitações",
            "procurando solicitacoes",
            "ficar offline",
            "ficar online",
            "oportunidades",
            "missões",
            "missoes",
            "ganhos de hoje",
            "ver promoções",
            "ver promocoes",
            "zona de preço dinâmico",
            "zona de preco dinamico",
            "alta demanda na região",
            "alta demanda na regiao"
        )

        private val ACTION_BUTTON_MARKERS = listOf(
            "tenho interesse",
            "aceitar",
            "solicitação exclusiva",
            "solicitacao exclusiva"
        )

        // Ex: R$ 1,34/km ou R$ 1,48 / km
        private val PER_KM_REGEX = Regex(
            """R\$\s*(\d{1,3}[,\.]\d{2})\s*/\s*km""",
            RegexOption.IGNORE_CASE
        )

        // Ex: +R$ 1,75 incluído | + R$ 1,75 | Adicional incluído: R$ 1,75
        private val ADDITIONAL_REGEX = Regex(
            """(?:\+\s*R\$\s*(\d{1,3}[,\.]\d{2})(?:\s*inclu[ií]d[oa])?|adicional(?:\s+inclu[ií]d[oa])?[:\s]*R\$\s*(\d{1,3}[,\.]\d{2}))""",
            RegexOption.IGNORE_CASE
        )

        // Ex: R$ 27,78
        private val CURRENCY_REGEX = Regex(
            """([+\-]?)\s*R\$\s*(\d{1,4}[,\.]\d{2})""",
            RegexOption.IGNORE_CASE
        )

        // Ex: 5 min (3,1 km) | 5 minutos (3,1 km) | 6 min • 3,3 km | 4 min (850 m)
        private val TIME_DIST_REGEX = Regex(
            """(\d{1,3})\s*min(?:utos?)?\s*(?:\(|•|-|,|\s)+\s*(\d+(?:[,\.]\d+)?)\s*(km|m)\)?""",
            RegexOption.IGNORE_CASE
        )

        // Ex: ★ 4,91 (823) | 4,91 (753) | 4.91 (823)
        private val RATING_WITH_COUNT_REGEX = Regex(
            """(?:[★*☆]\s*)?([1-5][,\.]\d{2})\s*\((\d{1,6})\)"""
        )

        // Ex: ★ 4,91 (quando não vem quantidade)
        private val STANDALONE_RATING_REGEX = Regex(
            """[★*☆]\s*([1-5][,\.]\d{2})(?!\s*(?:/\s*km|km|m\b))"""
        )

        // Linhas típicas de endereço brasileiro
        private val ADDRESS_HINT_REGEX = Regex(
            """\b(?:r\.|rua|av\.?|avenida|estr\.?|estrada|rod\.?|rodovia|al\.?|alameda|trav\.?|travessa|pç|pça\.?|praça|praca|largo|viaduto|marginal|rj|sp|mg|ba|pr|rs|df|ce|pe|go|sc)\b""",
            RegexOption.IGNORE_CASE
        )
    }

    fun parse(
        rawText: String,
        source: DetectionSource = DetectionSource.MEDIA_PROJECTION_OCR,
        hasVisualWhiteCard: Boolean = true
    ): ParseResult {
        val cleanedLines = rawText
            .lines()
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotBlank() }

        if (cleanedLines.isEmpty()) {
            return ParseResult.Rejected("Nenhum texto legível encontrado", "")
        }

        val normalizedFull = cleanedLines.joinToString("\n")
        val lowerFull = normalizedFull.lowercase(Locale("pt", "BR"))

        // Extrai blocos estruturais principais
        val hasActionButton = ACTION_BUTTON_MARKERS.any { lowerFull.contains(it) }
        val hasHomeMarkers = HOME_OR_NON_CARD_MARKERS.any { lowerFull.contains(it) }

        val timeDistMatches = TIME_DIST_REGEX.findAll(normalizedFull).toList()

        // Rejeição imediata de tela inicial / oportunidades / mapa dinâmico
        if (hasHomeMarkers && (!hasActionButton || timeDistMatches.size < 2)) {
            return ParseResult.Rejected(
                reason = "Tela inicial, oportunidades ou mapa do Uber Driver detectado (não é cartão de solicitação)",
                rawTextPreview = normalizedFull.take(180)
            )
        }

        // Detecta categoria
        val category = detectCategory(cleanedLines)

        // Detecta valor por km e adicional primeiro para não confundir com valor principal
        val perKmMatch = PER_KM_REGEX.find(normalizedFull)
        val perKmRate = perKmMatch?.groupValues?.getOrNull(1)?.let(::parseBrDecimal)

        val additionalMatch = ADDITIONAL_REGEX.find(normalizedFull)
        val additionalRaw = additionalMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: additionalMatch?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }
        val additionalIncluded = additionalRaw?.let(::parseBrDecimal)

        // Extrai valor total da corrida ignorando per-km e adicional (+R$ X,XX)
        val totalFare = extractMainFare(
            lines = cleanedLines,
            perKmRate = perKmRate,
            additionalIncluded = additionalIncluded
        )

        // Se só há valores soltos de preço dinâmico no mapa (ex: +R$ 4,50 / R$ 6,00) sem estrutura de viagem
        if (timeDistMatches.isEmpty() && !hasActionButton) {
            return ParseResult.Rejected(
                reason = "Valores isolados de mapa dinâmico ou tela sem estrutura de solicitação",
                rawTextPreview = normalizedFull.take(180)
            )
        }

        if (totalFare == null || totalFare <= 0.0) {
            return ParseResult.Rejected(
                reason = "Valor da corrida não identificado com segurança",
                rawTextPreview = normalizedFull.take(180)
            )
        }

        // Nota e quantidade de avaliações
        var passengerRating: Double? = null
        var ratingCount: Int? = null
        val ratingCountMatch = RATING_WITH_COUNT_REGEX.find(normalizedFull)
        if (ratingCountMatch != null) {
            val parsedRating = parseBrDecimal(ratingCountMatch.groupValues[1])
            if (parsedRating != null && parsedRating in 1.0..5.0) {
                passengerRating = parsedRating
                ratingCount = ratingCountMatch.groupValues[2].toIntOrNull()
            }
        } else {
            val standaloneRatingMatch = STANDALONE_RATING_REGEX.find(normalizedFull)
            if (standaloneRatingMatch != null) {
                val parsedRating = parseBrDecimal(standaloneRatingMatch.groupValues[1])
                if (parsedRating != null && parsedRating in 1.0..5.0) {
                    passengerRating = parsedRating
                }
            }
        }

        // Embarque (1º par tempo + distância) e Viagem (2º par tempo + distância)
        var pickupMinutes: Int? = null
        var pickupDistanceKm: Double? = null
        var pickupIsMeters = false
        var tripMinutes: Int? = null
        var tripDistanceKm: Double? = null
        var tripIsMeters = false

        if (timeDistMatches.isNotEmpty()) {
            val first = timeDistMatches[0]
            pickupMinutes = first.groupValues[1].toIntOrNull()
            val rawDist = parseBrDecimal(first.groupValues[2])
            val unit = first.groupValues[3].lowercase(Locale.ROOT)
            if (rawDist != null) {
                if (unit == "m") {
                    pickupIsMeters = true
                    pickupDistanceKm = rawDist / 1000.0
                } else {
                    pickupDistanceKm = rawDist
                }
            }
        }

        if (timeDistMatches.size >= 2) {
            val second = timeDistMatches[1]
            tripMinutes = second.groupValues[1].toIntOrNull()
            val rawDist = parseBrDecimal(second.groupValues[2])
            val unit = second.groupValues[3].lowercase(Locale.ROOT)
            if (rawDist != null) {
                if (unit == "m") {
                    tripIsMeters = true
                    tripDistanceKm = rawDist / 1000.0
                } else {
                    tripDistanceKm = rawDist
                }
            }
        }

        // Endereços imediatamente após os blocos de tempo/distância
        val (pickupAddress, destinationAddress) = extractAddresses(cleanedLines)

        // Pontuação estrutural: garante que é um cartão real e nunca ruído de mapa
        var structuralScore = 0
        if (category != null) structuralScore++
        if (totalFare > 0.0) structuralScore++
        if (perKmRate != null) structuralScore++
        if (pickupMinutes != null && pickupDistanceKm != null) structuralScore++
        if (tripMinutes != null && tripDistanceKm != null) structuralScore++
        if (pickupAddress != null || destinationAddress != null) structuralScore++
        if (hasActionButton) structuralScore++
        if (passengerRating != null) structuralScore++

        if (structuralScore < 3 || (timeDistMatches.size < 2 && !hasActionButton)) {
            return ParseResult.Rejected(
                reason = "Estrutura insuficiente para confirmar cartão de corrida (score=$structuralScore)",
                rawTextPreview = normalizedFull.take(180)
            )
        }

        if (!hasVisualWhiteCard && !hasActionButton && structuralScore < 4) {
            return ParseResult.Rejected(
                reason = "Cartão branco visual não confirmado e poucos elementos textuais",
                rawTextPreview = normalizedFull.take(180)
            )
        }

        val fareConf = if (totalFare >= 3.0) 0.96f else 0.72f
        val fieldConfidence = FieldConfidence(
            totalFare = fareConf,
            category = if (category != null) 0.95f else 0f,
            perKmRate = if (perKmRate != null) 0.93f else 0f,
            additionalIncluded = if (additionalIncluded != null) 0.92f else 0f,
            passengerRating = if (passengerRating != null) 0.90f else 0f,
            ratingCount = if (ratingCount != null) 0.90f else 0f,
            pickupTiming = if (pickupMinutes != null && pickupDistanceKm != null) 0.94f else 0f,
            pickupAddress = if (pickupAddress != null) 0.88f else 0f,
            tripTiming = if (tripMinutes != null && tripDistanceKm != null) 0.94f else 0f,
            destinationAddress = if (destinationAddress != null) 0.88f else 0f
        )

        val overallConfidence = (
            (if (hasVisualWhiteCard) 0.15f else 0.05f) +
                (structuralScore.coerceAtMost(7) / 7f) * 0.55f +
                fareConf * 0.30f
            ).coerceIn(0f, 1f)

        val card = RideRequestCard(
            category = category,
            totalFare = totalFare,
            perKmRate = perKmRate,
            additionalIncluded = additionalIncluded,
            passengerRating = passengerRating,
            ratingCount = ratingCount,
            pickupMinutes = pickupMinutes,
            pickupDistanceKm = pickupDistanceKm,
            pickupIsMeters = pickupIsMeters,
            pickupAddress = pickupAddress,
            tripMinutes = tripMinutes,
            tripDistanceKm = tripDistanceKm,
            tripIsMeters = tripIsMeters,
            destinationAddress = destinationAddress,
            hasInterestButton = hasActionButton,
            hasCloseButton = cleanedLines.any { it == "×" || it.equals("X", ignoreCase = true) || it.equals("Fechar", ignoreCase = true) },
            structuralScore = structuralScore,
            overallConfidence = overallConfidence,
            fieldConfidence = fieldConfidence,
            detectionSource = source,
            rawText = normalizedFull
        )

        if (!card.isValidForAnnouncement) {
            return ParseResult.Rejected(
                reason = "Confiança mínima não atingida para anúncio seguro",
                rawTextPreview = normalizedFull.take(180)
            )
        }

        return ParseResult.ValidCard(card)
    }

    private fun detectCategory(lines: List<String>): String? {
        for (line in lines.take(6)) {
            for (cat in KNOWN_CATEGORIES) {
                if (line.equals(cat, ignoreCase = true) ||
                    Regex("""\b${Regex.escape(cat)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)
                ) {
                    return cat
                }
            }
        }
        return null
    }

    private fun extractMainFare(
        lines: List<String>,
        perKmRate: Double?,
        additionalIncluded: Double?
    ): Double? {
        val candidates = mutableListOf<Double>()
        for (line in lines) {
            val lower = line.lowercase(Locale("pt", "BR"))
            if (lower.contains("/km") || lower.contains("incluíd") || lower.contains("incluid") || lower.contains("adicional")) {
                continue
            }
            for (match in CURRENCY_REGEX.findAll(line)) {
                val sign = match.groupValues[1]
                if (sign == "+") continue // Geralmente adicional dinâmico (+R$ 4,50)
                val value = parseBrDecimal(match.groupValues[2]) ?: continue
                if (perKmRate != null && kotlin.math.abs(value - perKmRate) < 0.001) continue
                if (additionalIncluded != null && kotlin.math.abs(value - additionalIncluded) < 0.001) continue
                candidates.add(value)
            }
        }
        // Em cartões do Uber Driver, o valor principal aparece no topo do cartão antes dos detalhes
        return candidates.firstOrNull()
    }

    private fun extractAddresses(lines: List<String>): Pair<String?, String?> {
        val timingIndices = lines.indices.filter { idx ->
            TIME_DIST_REGEX.containsMatchIn(lines[idx])
        }

        if (timingIndices.isEmpty()) {
            // Fallback por heurística de endereço se tempo/distância estiver ausente em um dos trechos
            val addrLines = lines.filter { isLikelyAddressLine(it) }
            return when {
                addrLines.size >= 2 -> addrLines[0] to addrLines[1]
                addrLines.size == 1 -> addrLines[0] to null
                else -> null to null
            }
        }

        val pickupIdx = timingIndices[0]
        val tripIdx = timingIndices.getOrNull(1)

        val pickupAddress = collectAddressAfter(
            lines = lines,
            startAfterIndex = pickupIdx,
            stopBeforeIndex = tripIdx ?: lines.size
        )

        val destinationAddress = if (tripIdx != null) {
            collectAddressAfter(
                lines = lines,
                startAfterIndex = tripIdx,
                stopBeforeIndex = lines.size
            )
        } else {
            null
        }

        return pickupAddress to destinationAddress
    }

    private fun collectAddressAfter(
        lines: List<String>,
        startAfterIndex: Int,
        stopBeforeIndex: Int
    ): String? {
        val collected = mutableListOf<String>()
        for (i in (startAfterIndex + 1) until stopBeforeIndex) {
            val line = lines[i]
            val lower = line.lowercase(Locale("pt", "BR"))
            if (ACTION_BUTTON_MARKERS.any { lower.contains(it) }) break
            if (TIME_DIST_REGEX.containsMatchIn(line)) break
            if (PER_KM_REGEX.containsMatchIn(line) || ADDITIONAL_REGEX.containsMatchIn(line)) continue
            if (RATING_WITH_COUNT_REGEX.containsMatchIn(line)) continue
            if (line == "×" || line.equals("X", ignoreCase = true)) continue
            if (line.length < 4) continue
            collected.add(line)
            if (collected.size >= 2) break
        }
        if (collected.isEmpty()) return null
        return collected.joinToString(", ").replace(Regex(""",\s*,"""), ",")
    }

    private fun isLikelyAddressLine(line: String): Boolean {
        val lower = line.lowercase(Locale("pt", "BR"))
        if (ACTION_BUTTON_MARKERS.any { lower.contains(it) }) return false
        if (CURRENCY_REGEX.containsMatchIn(line)) return false
        return ADDRESS_HINT_REGEX.containsMatchIn(line) || (line.contains(",") && line.length >= 10)
    }

    private fun parseBrDecimal(raw: String): Double? {
        return raw.trim().replace(",", ".").toDoubleOrNull()
    }
}
