package com.assistentedecorridas.app.parser

import com.assistentedecorridas.app.domain.RideRequestCard
import java.util.Locale
import kotlin.math.abs

/**
 * Garante que o mesmo cartão não seja anunciado repetidamente enquanto permanecer na tela,
 * mas permite anunciar imediatamente quando um novo cartão aparecer (mesmo com valor semelhante).
 */
class DuplicateGuard(
    private val absentFramesThreshold: Int = 2,
    private val minimumReannounceWindowMs: Long = 1_200L
) {
    private var lastAnnouncedCard: RideRequestCard? = null
    private var lastAnnouncedAtMs: Long = 0L
    private var absentFrameCount: Int = 0
    private var cardWasAbsentSinceLastAnnouncement: Boolean = false

    fun onNoCardDetected() {
        if (lastAnnouncedCard != null) {
            absentFrameCount++
            if (absentFrameCount >= absentFramesThreshold) {
                cardWasAbsentSinceLastAnnouncement = true
            }
        }
    }

    fun shouldAnnounce(card: RideRequestCard, nowMs: Long = System.currentTimeMillis()): Boolean {
        absentFrameCount = 0
        val previous = lastAnnouncedCard

        if (previous == null) {
            markAnnounced(card, nowMs)
            return true
        }

        val isSameRequest = isSameRideRequest(previous, card)

        // Se o cartão permanece na tela (sem ausência confirmada) e representa a mesma corrida -> suprimir
        if (!cardWasAbsentSinceLastAnnouncement && isSameRequest) {
            return false
        }

        // Se desapareceu e reapareceu imediatamente igual (ex: oclusão rápida < janela mínima)
        if (isSameRequest && (nowMs - lastAnnouncedAtMs) < minimumReannounceWindowMs) {
            return false
        }

        // Se houve ausência real confirmada (desapareceu e surgiu outro cartão, mesmo com valor igual)
        // ou se os campos estruturais identificam uma corrida diferente -> anunciar!
        if (cardWasAbsentSinceLastAnnouncement || !isSameRequest) {
            markAnnounced(card, nowMs)
            return true
        }

        return false
    }

    fun reset() {
        lastAnnouncedCard = null
        lastAnnouncedAtMs = 0L
        absentFrameCount = 0
        cardWasAbsentSinceLastAnnouncement = false
    }

    private fun markAnnounced(card: RideRequestCard, nowMs: Long) {
        lastAnnouncedCard = card
        lastAnnouncedAtMs = nowMs
        absentFrameCount = 0
        cardWasAbsentSinceLastAnnouncement = false
    }

    /**
     * Comparação multifatorial: nunca usa apenas o valor da corrida.
     * Considera valor, adicional, tempo/distância de embarque, tempo/distância da viagem,
     * endereços normalizados e avaliação.
     */
    internal fun isSameRideRequest(a: RideRequestCard, b: RideRequestCard): Boolean {
        val fareDiff = abs((a.totalFare ?: 0.0) - (b.totalFare ?: 0.0))
        if (fareDiff > 0.05) return false

        val addDiff = abs((a.additionalIncluded ?: 0.0) - (b.additionalIncluded ?: 0.0))
        if (addDiff > 0.05) return false

        if (a.pickupMinutes != null && b.pickupMinutes != null && abs(a.pickupMinutes - b.pickupMinutes) > 1) {
            return false
        }
        if (a.tripMinutes != null && b.tripMinutes != null && abs(a.tripMinutes - b.tripMinutes) > 1) {
            return false
        }

        if (a.tripDistanceKm != null && b.tripDistanceKm != null && abs(a.tripDistanceKm - b.tripDistanceKm) > 0.3) {
            return false
        }
        if (a.pickupDistanceKm != null && b.pickupDistanceKm != null && abs(a.pickupDistanceKm - b.pickupDistanceKm) > 0.3) {
            return false
        }

        val destA = normalizeText(a.destinationAddress)
        val destB = normalizeText(b.destinationAddress)
        if (destA.isNotEmpty() && destB.isNotEmpty() && tokenSimilarity(destA, destB) < 0.65) {
            return false
        }

        val origA = normalizeText(a.pickupAddress)
        val origB = normalizeText(b.pickupAddress)
        if (origA.isNotEmpty() && origB.isNotEmpty() && tokenSimilarity(origA, origB) < 0.65) {
            return false
        }

        if (a.ratingCount != null && b.ratingCount != null && a.ratingCount != b.ratingCount) {
            return false
        }

        return true
    }

    private fun normalizeText(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return input
            .lowercase(Locale("pt", "BR"))
            .replace(Regex("""[^a-z0-9àáâãéêíóôõúç\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun tokenSimilarity(a: String, b: String): Double {
        val tokensA = a.split(" ").filter { it.length >= 2 }.toSet()
        val tokensB = b.split(" ").filter { it.length >= 2 }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val intersection = tokensA.intersect(tokensB).size
        val union = tokensA.union(tokensB).size
        return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
    }
}
