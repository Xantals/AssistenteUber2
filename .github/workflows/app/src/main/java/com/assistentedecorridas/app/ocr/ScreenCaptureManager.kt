package com.assistentedecorridas.app.ocr

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.nio.ByteBuffer

sealed class CaptureFrameResult {
    data class TextExtracted(
        val text: String,
        val visualWhiteCardFound: Boolean,
        val visualMessage: String
    ) : CaptureFrameResult()

    data class NoCardOnScreen(val reason: String) : CaptureFrameResult()
    data class CaptureBlockedOrFailed(val reason: String, val isPermissionRevoked: Boolean = false) : CaptureFrameResult()
}

/**
 * Gerencia captura de tela leve via MediaProjection (largura máx. 720px + reuso de buffer Bitmap)
 * e Google ML Kit OCR local offline.
 */
class ScreenCaptureManager(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val projectionManager = appContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    private val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val visualValidator = CardVisualValidator()

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var reusableBufferBitmap: Bitmap? = null
    private var reusableScreenBitmap: Bitmap? = null

    private var currentWidth = 0
    private var currentHeight = 0
    private var currentDensity = 0
    private var consecutiveBlackFrames = 0

    var onProjectionRevoked: ((String) -> Unit)? = null

    fun start(resultCode: Int, data: Intent): Boolean {
        stop()
        val projection = projectionManager.getMediaProjection(resultCode, data) ?: return false
        mediaProjection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stop()
                onProjectionRevoked?.invoke("Permissão de captura de tela encerrada pelo usuário ou pelo Android.")
            }
        }, Handler(Looper.getMainLooper()))

        ensureVirtualDisplayMatchesScreen()
        return virtualDisplay != null
    }

    @SuppressLint("WrongConstant")
    private fun ensureVirtualDisplayMatchesScreen() {
        val projection = mediaProjection ?: return
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)

        // Limita a largura a 720px para reduzir ~55% do uso de RAM/CPU mantendo alta nitidez no OCR
        val scale = if (metrics.widthPixels > 720) 720f / metrics.widthPixels.toFloat() else 1.0f
        val targetWidth = ((metrics.widthPixels * scale).toInt()).coerceAtLeast(360)
        val targetHeight = ((metrics.heightPixels * scale).toInt()).coerceAtLeast(640)
        val density = metrics.densityDpi

        if (targetWidth == currentWidth && targetHeight == currentHeight && virtualDisplay != null) {
            return
        }

        virtualDisplay?.release()
        imageReader?.close()
        reusableBufferBitmap?.recycle()
        reusableBufferBitmap = null
        reusableScreenBitmap?.recycle()
        reusableScreenBitmap = null

        currentWidth = targetWidth
        currentHeight = targetHeight
        currentDensity = density

        imageReader = ImageReader.newInstance(targetWidth, targetHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection.createVirtualDisplay(
            "AssistenteCorridasCapture",
            targetWidth,
            targetHeight,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    suspend fun captureAndRecognize(): CaptureFrameResult {
        if (mediaProjection == null) {
            return CaptureFrameResult.CaptureBlockedOrFailed(
                reason = "MediaProjection não está ativo.",
                isPermissionRevoked = true
            )
        }

        ensureVirtualDisplayMatchesScreen()
        val reader = imageReader ?: return CaptureFrameResult.CaptureBlockedOrFailed("ImageReader indisponível.")
        val image = reader.acquireLatestImage() ?: return CaptureFrameResult.NoCardOnScreen("Aguardando próximo quadro de tela.")

        var croppedBitmap: Bitmap? = null
        try {
            val planes = image.planes
            val buffer: ByteBuffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * currentWidth
            val bufferWidth = currentWidth + rowPadding / pixelStride

            val fullBitmap = obtainBufferBitmap(bufferWidth, currentHeight)
            buffer.rewind()
            fullBitmap.copyPixelsFromBuffer(buffer)

            val screenBitmap = if (fullBitmap.width != currentWidth) {
                val cropped = obtainScreenBitmap(currentWidth, currentHeight)
                val pixels = IntArray(currentWidth * currentHeight)
                fullBitmap.getPixels(pixels, 0, currentWidth, 0, 0, currentWidth, currentHeight)
                cropped.setPixels(pixels, 0, currentWidth, 0, 0, currentWidth, currentHeight)
                cropped
            } else {
                fullBitmap
            }

            if (isFrameCompletelyBlack(screenBitmap)) {
                consecutiveBlackFrames++
                if (consecutiveBlackFrames >= 3) {
                    return CaptureFrameResult.CaptureBlockedOrFailed(
                        reason = "A tela está bloqueada para captura (FLAG_SECURE ou tela protegida)."
                    )
                }
                return CaptureFrameResult.NoCardOnScreen("Quadro escuro ignorado.")
            }
            consecutiveBlackFrames = 0

            val visualCheck = visualValidator.locateWhiteOverlayCard(screenBitmap)
            if (!visualCheck.detected || visualCheck.boundingBox == null) {
                return CaptureFrameResult.NoCardOnScreen(visualCheck.reason)
            }

            croppedBitmap = visualValidator.cropCardBitmap(screenBitmap, visualCheck.boundingBox)
            val inputImage = InputImage.fromBitmap(croppedBitmap, 0)
            val visionText: Text = textRecognizer.process(inputImage).await()

            val orderedText = visionText.textBlocks
                .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
                .flatMap { it.lines }
                .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
                .joinToString("\n") { it.text }

            if (orderedText.isBlank()) {
                return CaptureFrameResult.NoCardOnScreen("Nenhum texto legível no cartão detectado.")
            }

            return CaptureFrameResult.TextExtracted(
                text = orderedText,
                visualWhiteCardFound = true,
                visualMessage = visualCheck.reason
            )
        } catch (ex: Exception) {
            return CaptureFrameResult.CaptureBlockedOrFailed("Falha no OCR local: ${ex.message ?: "erro desconhecido"}")
        } finally {
            image.close()
            croppedBitmap?.recycle()
        }
    }

    private fun obtainBufferBitmap(width: Int, height: Int): Bitmap {
        val existing = reusableBufferBitmap
        if (existing != null && !existing.isRecycled && existing.width == width && existing.height == height) {
            return existing
        }
        existing?.recycle()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            reusableBufferBitmap = it
        }
    }

    private fun obtainScreenBitmap(width: Int, height: Int): Bitmap {
        val existing = reusableScreenBitmap
        if (existing != null && !existing.isRecycled && existing.width == width && existing.height == height) {
            return existing
        }
        existing?.recycle()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            reusableScreenBitmap = it
        }
    }

    private fun isFrameCompletelyBlack(bitmap: Bitmap): Boolean {
        val stepX = (bitmap.width / 8).coerceAtLeast(1)
        val stepY = (bitmap.height / 10).coerceAtLeast(1)
        var nonBlack = 0
        var y = stepY
        while (y < bitmap.height) {
            var x = stepX
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                if (r > 8 || g > 8 || b > 8) {
                    nonBlack++
                }
                x += stepX
            }
            y += stepY
        }
        return nonBlack == 0
    }

    fun stop() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        reusableBufferBitmap?.recycle()
        reusableBufferBitmap = null
        reusableScreenBitmap?.recycle()
        reusableScreenBitmap = null
        consecutiveBlackFrames = 0
    }

    fun close() {
        stop()
        textRecognizer.close()
    }
}
