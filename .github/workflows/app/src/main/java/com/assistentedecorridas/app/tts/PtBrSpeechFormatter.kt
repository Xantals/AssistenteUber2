package com.assistentedecorridas.app.tts

import com.assistentedecorridas.app.domain.RideFieldType
import com.assistentedecorridas.app.domain.RideRequestCard
import com.assistentedecorridas.app.domain.SpeechSettings
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Converte um cartão de corrida em frase natural em Português Brasileiro,
 * respeitando ordem personalizada, campos habilitados, prioridades e prefixo.
 */
class PtBrSpeechFormatter {

    fun formatAnnouncement(card: RideRequestCard, settings: SpeechSettings): String {
        val segments = mutableListOf<String>()
        if (settings.speakIntroPrefix) {
            segments.add("Nova solicitação.")
        }

        // Prioritários primeiro quando configurados, mantendo a ordem definida pelo usuário
        val orderedFields = buildEffectiveOrder(settings)

        // Rastreia combinações naturais (tempo + distância) para evitar repetição robótica
        val consumed = mutableSetOf<RideFieldType>()

        for (field in orderedFields) {
            if (field in consumed) continue
            if (!settings.enabledFields.contains(field)) continue

            when (field) {
                RideFieldType.CATEGORY -> {
                    card.category?.takeIf { it.isNotBlank() }?.let {
                        segments.add("${normalizeCategoryForSpeech(it)}.")
                    }
                }

                RideFieldType.TOTAL_FARE -> {
                    card.totalFare?.let {
                        segments.add("${currencyToWords(it)}.")
                    }
                }

                RideFieldType.PER_KM_RATE -> {
                    card.perKmRate?.let {
                        segments.add("${currencyToWords(it, includeCentsWord = false)} por quilômetro.")
                    }
                }

                RideFieldType.ADDITIONAL_INCLUDED -> {
                    card.additionalIncluded?.let {
                        segments.add("Adicional incluído de ${currencyToWords(it)}.")
                    }
                }

                RideFieldType.PICKUP_TIME, RideFieldType.PICKUP_DISTANCE -> {
                    val hasTime = settings.enabledFields.contains(RideFieldType.PICKUP_TIME) && card.pickupMinutes != null
                    val hasDist = settings.enabledFields.contains(RideFieldType.PICKUP_DISTANCE) && card.pickupDistanceKm != null
                    if (hasTime && hasDist) {
                        val timeText = minutesToWords(card.pickupMinutes!!)
                        val distText = distanceToWords(card.pickupDistanceKm!!, card.pickupIsMeters)
                        segments.add("Embarque em $timeText, $distText.")
                        consumed.add(RideFieldType.PICKUP_TIME)
                        consumed.add(RideFieldType.PICKUP_DISTANCE)
                    } else if (field == RideFieldType.PICKUP_TIME && card.pickupMinutes != null) {
                        segments.add("Embarque em ${minutesToWords(card.pickupMinutes)}.")
                    } else if (field == RideFieldType.PICKUP_DISTANCE && card.pickupDistanceKm != null) {
                        segments.add("Distância até passageiro de ${distanceToWords(card.pickupDistanceKm, card.pickupIsMeters)}.")
                    }
                }

                RideFieldType.PICKUP_ADDRESS -> {
                    card.pickupAddress?.takeIf { it.isNotBlank() }?.let {
                        segments.add("Origem: ${expandAddressAbbreviations(it)}.")
                    }
                }

                RideFieldType.TRIP_TIME, RideFieldType.TRIP_DISTANCE -> {
                    val hasTime = settings.enabledFields.contains(RideFieldType.TRIP_TIME) && card.tripMinutes != null
                    val hasDist = settings.enabledFields.contains(RideFieldType.TRIP_DISTANCE) && card.tripDistanceKm != null
                    if (hasTime && hasDist) {
                        val timeText = minutesToWords(card.tripMinutes!!)
                        val distText = distanceToWords(card.tripDistanceKm!!, card.tripIsMeters)
                        segments.add("Viagem de $timeText, $distText.")
                        consumed.add(RideFieldType.TRIP_TIME)
                        consumed.add(RideFieldType.TRIP_DISTANCE)
                    } else if (field == RideFieldType.TRIP_TIME && card.tripMinutes != null) {
                        segments.add("Viagem de ${minutesToWords(card.tripMinutes)}.")
                    } else if (field == RideFieldType.TRIP_DISTANCE && card.tripDistanceKm != null) {
                        segments.add("Distância da viagem de ${distanceToWords(card.tripDistanceKm, card.tripIsMeters)}.")
                    }
                }

                RideFieldType.DESTINATION_ADDRESS -> {
                    card.destinationAddress?.takeIf { it.isNotBlank() }?.let {
                        segments.add("Destino: ${expandAddressAbbreviations(it)}.")
                    }
                }

                RideFieldType.PASSENGER_RATING, RideFieldType.RATING_COUNT -> {
                    val hasRating = settings.enabledFields.contains(RideFieldType.PASSENGER_RATING) && card.passengerRating != null
                    val hasCount = settings.enabledFields.contains(RideFieldType.RATING_COUNT) && card.ratingCount != null
                    if (hasRating && hasCount && field == RideFieldType.PASSENGER_RATING) {
                        segments.add("Avaliação do passageiro: ${decimalToWords(card.passengerRating!!, twoDecimals = true)}, com ${integerToWords(card.ratingCount!!)} avaliações.")
                        consumed.add(RideFieldType.PASSENGER_RATING)
                        consumed.add(RideFieldType.RATING_COUNT)
                    } else if (field == RideFieldType.PASSENGER_RATING && card.passengerRating != null) {
                        segments.add("Avaliação do passageiro: ${decimalToWords(card.passengerRating, twoDecimals = true)}.")
                    } else if (field == RideFieldType.RATING_COUNT && card.ratingCount != null) {
                        segments.add("${integerToWords(card.ratingCount)} avaliações.")
                    }
                }

                else -> Unit
            }
        }

        return segments.joinToString(" ").trim()
    }

    private fun buildEffectiveOrder(settings: SpeechSettings): List<RideFieldType> {
        val base = settings.fieldOrder.ifEmpty { RideFieldType.DEFAULT_ORDER }
        if (settings.priorityFields.isEmpty()) return base
        val prioritized = base.filter { it in settings.priorityFields }
        val remaining = base.filterNot { it in settings.priorityFields }
        return prioritized + remaining
    }

    fun currencyToWords(amount: Double, includeCentsWord: Boolean = true): String {
        val totalCents = (amount * 100.0).roundToInt()
        val reais = totalCents / 100
        val centavos = totalCents % 100

        val reaisPart = when (reais) {
            0 -> ""
            1 -> "um real"
            else -> "${integerToWords(reais)} reais"
        }

        val centavosPart = when {
            centavos == 0 -> ""
            !includeCentsWord && reais > 0 -> integerToWords(centavos)
            centavos == 1 -> "um centavo"
            else -> "${integerToWords(centavos)} centavos"
        }

        val combined = when {
            reaisPart.isNotEmpty() && centavosPart.isNotEmpty() -> "$reaisPart e $centavosPart"
            reaisPart.isNotEmpty() -> reaisPart
            centavosPart.isNotEmpty() -> centavosPart
            else -> "zero reais"
        }

        return combined.replaceFirstChar { it.titlecase(Locale("pt", "BR")) }
    }

    fun minutesToWords(minutes: Int): String {
        return if (minutes == 1) "um minuto" else "${integerToWords(minutes)} minutos"
    }

    fun distanceToWords(distanceKm: Double, isMeters: Boolean = false): String {
        if (isMeters || distanceKm < 1.0) {
            val meters = (distanceKm * 1000.0).roundToInt()
            if (meters in 1..999) {
                return "${integerToWords(meters)} metros"
            }
        }
        val roundedTenths = (distanceKm * 10.0).roundToInt()
        val whole = roundedTenths / 10
        val tenths = roundedTenths % 10
        return if (tenths == 0) {
            val unit = if (whole == 1) "quilômetro" else "quilômetros"
            "${integerToWords(whole)} $unit"
        } else {
            "${integerToWords(whole)} vírgula ${integerToWords(tenths)} quilômetros"
        }
    }

    fun decimalToWords(value: Double, twoDecimals: Boolean = false): String {
        val scale = if (twoDecimals) 100 else 10
        val scaled = (value * scale).roundToInt()
        val whole = scaled / scale
        val frac = scaled % scale
        return if (frac == 0) {
            integerToWords(whole)
        } else {
            val fracText = if (twoDecimals && frac < 10) "zero ${integerToWords(frac)}" else integerToWords(frac)
            "${integerToWords(whole)} vírgula $fracText"
        }
    }

    fun expandAddressAbbreviations(address: String): String {
        return address
            .replace(Regex("""\bEstr\.\s*""", RegexOption.IGNORE_CASE), "Estrada ")
            .replace(Regex("""\bAv\.\s*""", RegexOption.IGNORE_CASE), "Avenida ")
            .replace(Regex("""\bR\.\s*""", RegexOption.IGNORE_CASE), "Rua ")
            .replace(Regex("""\bRod\.\s*""", RegexOption.IGNORE_CASE), "Rodovia ")
            .replace(Regex("""\bAl\.\s*""", RegexOption.IGNORE_CASE), "Alameda ")
            .replace(Regex("""\bPça\.\s*""", RegexOption.IGNORE_CASE), "Praça ")
            .replace(Regex("""\bDr\.\s*""", RegexOption.IGNORE_CASE), "Doutor ")
            .replace(Regex("""\bProf\.\s*""", RegexOption.IGNORE_CASE), "Professor ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun normalizeCategoryForSpeech(category: String): String {
        return when (category.lowercase(Locale("pt", "BR"))) {
            "uberx" -> "UberX"
            "uberx vip" -> "UberX VIP"
            else -> category
        }
    }

    fun integerToWords(number: Int): String {
        if (number == 0) return "zero"
        if (number < 0) return "menos ${integerToWords(-number)}"
        if (number >= 1_000_000) return number.toString()

        val thousands = number / 1000
        val remainder = number % 1000

        val thousandsPart = when (thousands) {
            0 -> ""
            1 -> "mil"
            else -> "${underThousandToWords(thousands)} mil"
        }

        val remainderPart = if (remainder > 0) underThousandToWords(remainder) else ""

        return when {
            thousandsPart.isNotEmpty() && remainderPart.isNotEmpty() -> {
                val connector = if (remainder < 100 || remainder % 100 == 0) " e " else " "
                "$thousandsPart$connector$remainderPart"
            }
            thousandsPart.isNotEmpty() -> thousandsPart
            else -> remainderPart
        }
    }

    private fun underThousandToWords(n: Int): String {
        if (n == 100) return "cem"
        val units = arrayOf("", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove")
        val teens = arrayOf("dez", "onze", "doze", "treze", "quatorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove")
        val tens = arrayOf("", "", "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa")
        val hundreds = arrayOf("", "cento", "duzentos", "trezentos", "quatrocentos", "quinhentos", "seiscentos", "setecentos", "oitocentos", "novecentos")

        val h = n / 100
        val rest = n % 100
        val parts = mutableListOf<String>()

        if (h > 0) parts.add(hundreds[h])
        if (rest in 10..19) {
            parts.add(teens[rest - 10])
        } else {
            val t = rest / 10
            val u = rest % 10
            if (t > 0) parts.add(tens[t])
            if (u > 0) parts.add(units[u])
        }
        return parts.joinToString(" e ")
    }
}
