package com.assistentedecorridas.app.ocr

import android.graphics.Bitmap
import android.graphics.Rect

data class CardRegionResult(
    val detected: Boolean,
    val boundingBox: Rect? = null,
    val whiteCoverageRatio: Float = 0f,
    val reason: String
)

/**
 * Valida geometricamente se existe um cartão retangular branco sobreposto ao mapa,
 * usando leitura em lote de linhas (getPixels) para consumo mínimo de CPU e bateria.
 */
class CardVisualValidator {

    private var rowBuffer: IntArray = IntArray(0)

    fun locateWhiteOverlayCard(bitmap: Bitmap): CardRegionResult {
        val width = bitmap.width
        val height = bitmap.height
        if (width < 200 || height < 300) {
            return CardRegionResult(false, null, 0f, "Frame muito pequeno para análise")
        }

        if (rowBuffer.size < width) {
            rowBuffer = IntArray(width)
        }

        val sampleStepX = (width / 40).coerceAtLeast(4)
        val sampleStepY = (height / 64).coerceAtLeast(4)

        val startY = (height * 0.08f).toInt()
        val endY = (height * 0.96f).toInt()
        val startX = (width * 0.04f).toInt()
        val endX = (width * 0.96f).toInt()

        val rowWhiteRatios = FloatArray(height)

        var y = startY
        while (y < endY) {
            bitmap.getPixels(rowBuffer, 0, width, 0, y, width, 1)
            var whiteCount = 0
            var totalSamples = 0
            var x = startX
            while (x < endX) {
                if (isCardWhiteOrDarkText(rowBuffer[x])) {
                    whiteCount++
                }
                totalSamples++
                x += sampleStepX
            }
            rowWhiteRatios[y] = if (totalSamples > 0) whiteCount.toFloat() / totalSamples else 0f
            y += sampleStepY
        }

        var bestStartY = -1
        var bestEndY = -1
        var currentStart = -1

        var scanY = startY
        while (scanY < endY) {
            if (rowWhiteRatios[scanY] >= 0.62f) {
                if (currentStart == -1) currentStart = scanY
            } else if (currentStart != -1) {
                if ((scanY - currentStart) > (bestEndY - bestStartY)) {
                    bestStartY = currentStart
                    bestEndY = scanY
                }
                currentStart = -1
            }
            scanY += sampleStepY
        }
        if (currentStart != -1 && (endY - currentStart) > (bestEndY - bestStartY)) {
            bestStartY = currentStart
            bestEndY = endY
        }

        if (bestStartY == -1) {
            return CardRegionResult(false, reason = "Nenhum cartão retangular branco sobreposto ao mapa")
        }

        val heightRatio = (bestEndY - bestStartY).toFloat() / height.toFloat()
        if (heightRatio < 0.20f) {
            return CardRegionResult(false, reason = "Região branca muito pequena (${(heightRatio * 100).toInt()}%)")
        }
        if (heightRatio > 0.78f) {
            return CardRegionResult(false, reason = "Tela predominantemente branca (${(heightRatio * 100).toInt()}%) — menu ou ganhos")
        }

        val aboveY = (bestStartY - sampleStepY * 3).coerceAtLeast(startY)
        val rect = Rect(
            (width * 0.02f).toInt(),
            (bestStartY - sampleStepY).coerceAtLeast(0),
            (width * 0.98f).toInt(),
            (bestEndY + sampleStepY).coerceAtMost(height)
        )

        var sum = 0f
        var count = 0
        var cy = bestStartY
        while (cy < bestEndY) {
            sum += rowWhiteRatios[cy]
            count++
            cy += sampleStepY
        }
        val avgCoverage = if (count > 0) sum / count else 0f

        if (rowWhiteRatios[aboveY] > 0.85f && heightRatio > 0.65f) {
            return CardRegionResult(false, rect, avgCoverage, "Sem borda de contraste com o mapa")
        }

        return CardRegionResult(
            detected = true,
            boundingBox = rect,
            whiteCoverageRatio = avgCoverage,
            reason = "Cartão branco identificado (${(heightRatio * 100).toInt()}% da altura)"
        )
    }

    fun cropCardBitmap(source: Bitmap, rect: Rect): Bitmap {
        val left = rect.left.coerceIn(0, source.width - 1)
        val top = rect.top.coerceIn(0, source.height - 1)
        val width = (rect.right - left).coerceIn(1, source.width - left)
        val height = (rect.bottom - top).coerceIn(1, source.height - top)
        return Bitmap.createBitmap(source, left, top, width, height)
    }

    private fun isCardWhiteOrDarkText(pixel: Int): Boolean {
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        val isWhite = r >= 230 && g >= 230 && b >= 230
        val isDarkText = r <= 70 && g <= 70 && b <= 70
        return isWhite || isDarkText
    }
}
