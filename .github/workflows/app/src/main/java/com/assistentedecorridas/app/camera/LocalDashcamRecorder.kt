package com.assistentedecorridas.app.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DashcamClip(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

/**
 * Gravador de vídeo local leve (Camera2 + MediaRecorder H.264/AAC),
 * salvando arquivos separados a cada 2 minutos com rotação automática e limite de armazenamento.
 */
class LocalDashcamRecorder(private val context: Context) {

    companion object {
        const val SEGMENT_DURATION_MS = 120_000 // 2 minutos exatos
        private const val MAX_SEGMENTS_KEPT = 30 // Mantém os últimos 60 min (~540 MB em 720p leve)

        fun getRecordingsDir(context: Context): File {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            return File(base, "Dashcam").apply { if (!exists()) mkdirs() }
        }

        fun listSavedClips(context: Context): List<DashcamClip> {
            val dir = getRecordingsDir(context)
            return (dir.listFiles { f -> f.isFile && f.extension.equals("mp4", ignoreCase = true) } ?: emptyArray())
                .sortedByDescending { it.lastModified() }
                .map {
                    DashcamClip(
                        file = it,
                        name = it.name,
                        sizeBytes = it.length(),
                        lastModifiedMs = it.lastModified()
                    )
                }
        }
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var handlerThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var mediaRecorder: MediaRecorder? = null
    private var recorderSurface: Surface? = null

    @Volatile
    private var isRecording = false
    private var currentUseFrontCamera = true
    private var currentLowPower480p = true
    private var segmentCount = 0
    private var currentOutputFile: File? = null

    var onSegmentStarted: ((fileName: String, segmentNumber: Int) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    @SuppressLint("MissingPermission")
    fun start(useFrontCamera: Boolean, lowPower480p: Boolean) {
        if (isRecording) return
        currentUseFrontCamera = useFrontCamera
        currentLowPower480p = lowPower480p
        segmentCount = 0

        startBackgroundThread()

        val cameraId = selectCameraId(useFrontCamera)
        if (cameraId == null) {
            onError?.invoke("Nenhuma câmera disponível neste aparelho.")
            stop()
            return
        }

        try {
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            val videoSize = pickLightVideoSize(characteristics, lowPower480p)
            val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0

            val firstFile = createNextSegmentFile()
            currentOutputFile = firstFile
            segmentCount = 1

            setupMediaRecorder(firstFile, videoSize, sensorOrientation)

            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createCaptureSessionAndStart(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                    onError?.invoke("Câmera desconectada pelo sistema.")
                    stop()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    onError?.invoke("Erro ao abrir câmera (código $error).")
                    stop()
                }
            }, backgroundHandler)
        } catch (ex: Exception) {
            onError?.invoke("Falha ao iniciar gravação: ${ex.message ?: "erro desconhecido"}")
            stop()
        }
    }

    private fun createCaptureSessionAndStart(camera: CameraDevice) {
        val surface = recorderSurface ?: return
        try {
            val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            }

            @Suppress("DEPRECATION")
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    captureSession = session
                    try {
                        session.setRepeatingRequest(requestBuilder.build(), null, backgroundHandler)
                        mediaRecorder?.start()
                        isRecording = true
                        onSegmentStarted?.invoke(currentOutputFile?.name ?: "video.mp4", segmentCount)
                        pruneOldSegments()
                    } catch (ex: Exception) {
                        onError?.invoke("Erro ao iniciar captura de vídeo: ${ex.message}")
                        stop()
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onError?.invoke("Falha ao configurar sessão de vídeo.")
                    stop()
                }
            }, backgroundHandler)
        } catch (ex: Exception) {
            onError?.invoke("Erro ao criar sessão da câmera: ${ex.message}")
            stop()
        }
    }

    private fun setupMediaRecorder(outputFile: File, size: Size, sensorOrientation: Int) {
        mediaRecorder?.release()
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        recorder.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setOutputFile(outputFile.absolutePath)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setVideoSize(size.width, size.height)
            setVideoFrameRate(24)
            setVideoEncodingBitRate(if (currentLowPower480p) 850_000 else 1_400_000)
            setAudioEncodingBitRate(64_000)
            setAudioSamplingRate(44_100)
            setOrientationHint(sensorOrientation)
            setMaxDuration(SEGMENT_DURATION_MS)
            setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    rotateToNextTwoMinuteFile()
                }
            }
            prepare()
        }

        recorderSurface = recorder.surface
        mediaRecorder = recorder
    }

    private fun rotateToNextTwoMinuteFile() {
        if (!isRecording) return
        val nextFile = createNextSegmentFile()
        segmentCount++
        currentOutputFile = nextFile

        // Em API 26+, setNextOutputFile alterna o arquivo sem interromper a câmera;
        // se o hardware não suportar troca em voo, reinicia o ciclo de forma segura.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                mediaRecorder?.setNextOutputFile(nextFile)
                onSegmentStarted?.invoke(nextFile.name, segmentCount)
                pruneOldSegments()
                return
            }
        } catch (_: Exception) {
            // Fallback abaixo
        }

        restartSegmentFallback(nextFile)
    }

    private fun restartSegmentFallback(nextFile: File) {
        val cam = cameraDevice ?: return
        try {
            captureSession?.close()
            captureSession = null
            runCatching { mediaRecorder?.stop() }
            mediaRecorder?.release()
            mediaRecorder = null

            val characteristics = cameraManager.getCameraCharacteristics(cam.id)
            val videoSize = pickLightVideoSize(characteristics, currentLowPower480p)
            val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            setupMediaRecorder(nextFile, videoSize, sensorOrientation)
            createCaptureSessionAndStart(cam)
        } catch (ex: Exception) {
            onError?.invoke("Falha ao iniciar próximo arquivo de 2 min: ${ex.message}")
            stop()
        }
    }

    private fun createNextSegmentFile(): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(getRecordingsDir(context), "corrida_$stamp.mp4")
    }

    private fun pruneOldSegments() {
        val dir = getRecordingsDir(context)
        val files = (dir.listFiles { f -> f.isFile && f.extension.equals("mp4", ignoreCase = true) } ?: return)
            .sortedByDescending { it.lastModified() }
        if (files.size > MAX_SEGMENTS_KEPT) {
            files.drop(MAX_SEGMENTS_KEPT).forEach { file ->
                if (file.absolutePath != currentOutputFile?.absolutePath) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    private fun selectCameraId(useFront: Boolean): String? {
        val desiredFacing = if (useFront) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        val match = cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == desiredFacing
        }
        return match ?: cameraManager.cameraIdList.firstOrNull()
    }

    private fun pickLightVideoSize(characteristics: CameraCharacteristics, lowPower480p: Boolean): Size {
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
        val maxW = if (lowPower480p) 864 else 1280
        val maxH = if (lowPower480p) 480 else 720

        val candidates = sizes.filter {
            it.width <= maxW && it.height <= maxH && it.width >= 480
        }
        return candidates.maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: Size(640, 480)
    }

    private fun startBackgroundThread() {
        if (handlerThread != null) return
        handlerThread = HandlerThread("DashcamRecorderThread").apply { start() }
        backgroundHandler = Handler(handlerThread!!.looper)
    }

    private fun stopBackgroundThread() {
        handlerThread?.quitSafely()
        runCatching { handlerThread?.join(500) }
        handlerThread = null
        backgroundHandler = null
    }

    fun stop() {
        isRecording = false
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { mediaRecorder?.stop() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null
        recorderSurface?.release()
        recorderSurface = null
        stopBackgroundThread()
    }
}
