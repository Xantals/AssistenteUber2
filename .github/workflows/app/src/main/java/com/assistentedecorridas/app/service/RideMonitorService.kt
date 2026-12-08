package com.assistentedecorridas.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.assistentedecorridas.app.MainActivity
import com.assistentedecorridas.app.R
import com.assistentedecorridas.app.ocr.CaptureFrameResult
import com.assistentedecorridas.app.ocr.ScreenCaptureManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Serviço em Primeiro Plano responsável pelo monitoramento contínuo enquanto o Uber Driver
 * está em primeiro plano. Respeita Android 14+ foregroundServiceType="mediaProjection".
 */
class RideMonitorService : LifecycleService() {

    companion object {
        const val ACTION_START = "com.assistentedecorridas.app.action.START"
        const val ACTION_PAUSE = "com.assistentedecorridas.app.action.PAUSE"
        const val ACTION_RESUME = "com.assistentedecorridas.app.action.RESUME"
        const val ACTION_STOP = "com.assistentedecorridas.app.action.STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"

        private const val CHANNEL_ID = "ride_monitor_channel"
        private const val NOTIFICATION_ID = 4102
        private const val SCAN_INTERVAL_MS = 600L
    }

    private var captureManager: ScreenCaptureManager? = null
    private var scanJob: Job? = null
    private var isPaused = false
    private var hasMediaProjection = false

    override fun onCreate() {
        super.onCreate()
        MonitorCoordinator.initialize(this)
        createNotificationChannel()
        captureManager = ScreenCaptureManager(this).apply {
            onProjectionRevoked = { message ->
                scanJob?.cancel()
                hasMediaProjection = false
                MonitorCoordinator.onPermissionRevokedOrBlocked(message)
                stopSelf()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_PAUSE -> handlePause()
            ACTION_RESUME -> handleResume()
            ACTION_STOP -> handleStop()
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val projectionData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
        }

        if (resultCode != Activity.RESULT_OK || projectionData == null) {
            MonitorCoordinator.onPermissionRevokedOrBlocked(
                "Permissão de captura de tela não concedida. Não é possível iniciar OCR em segundo plano."
            )
            stopSelf()
            return
        }

        val notification = buildNotification(isPaused = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val started = captureManager?.start(resultCode, projectionData) == true
        if (!started) {
            MonitorCoordinator.onPermissionRevokedOrBlocked("Falha ao inicializar MediaProjection.")
            stopSelf()
            return
        }

        hasMediaProjection = true
        isPaused = false
        MonitorCoordinator.onServiceStarted(hasMediaProjection = true)
        if (android.provider.Settings.canDrawOverlays(this)) {
            startService(Intent(this, com.assistentedecorridas.app.overlay.FloatingQuickAccessService::class.java).apply {
                action = com.assistentedecorridas.app.overlay.FloatingQuickAccessService.ACTION_SHOW
            })
        }
        startScanLoop()
    }

    private fun handlePause() {
        isPaused = true
        MonitorCoordinator.onServicePaused()
        updateNotification(isPaused = true)
    }

    private fun handleResume() {
        isPaused = false
        MonitorCoordinator.onServiceResumed()
        updateNotification(isPaused = false)
    }

    private fun handleStop() {
        scanJob?.cancel()
        captureManager?.stop()
        startService(Intent(this, com.assistentedecorridas.app.overlay.FloatingQuickAccessService::class.java).apply {
            action = com.assistentedecorridas.app.overlay.FloatingQuickAccessService.ACTION_HIDE
        })
        MonitorCoordinator.onServiceStopped("Monitoramento interrompido pelo usuário.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startScanLoop() {
        scanJob?.cancel()
        scanJob = lifecycleScope.launch(Dispatchers.Default) {
            while (isActive) {
                if (!isPaused && hasMediaProjection) {
                    when (val result = captureManager?.captureAndRecognize()) {
                        is CaptureFrameResult.TextExtracted -> {
                            MonitorCoordinator.onOcrTextSnapshot(
                                rawText = result.text,
                                hasVisualWhiteCard = result.visualWhiteCardFound
                            )
                        }
                        is CaptureFrameResult.NoCardOnScreen -> {
                            MonitorCoordinator.onNoCardDetected(result.reason)
                        }
                        is CaptureFrameResult.CaptureBlockedOrFailed -> {
                            if (result.isPermissionRevoked) {
                                MonitorCoordinator.onPermissionRevokedOrBlocked(result.reason)
                                stopSelf()
                                break
                            } else {
                                MonitorCoordinator.reportDiagnostic("Captura/OCR", result.reason, isError = true)
                            }
                        }
                        null -> Unit
                    }
                }
                delay(SCAN_INTERVAL_MS)
            }
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(isPaused: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(isPaused))
    }

    private fun buildNotification(isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RideMonitorService::class.java).apply {
                action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopActionIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RideMonitorService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val statusTitle = if (isPaused) {
            "Assistente de Corridas (Pausado)"
        } else {
            "Monitorando solicitações do Uber Driver"
        }

        val statusText = if (isPaused) {
            "Leitura por voz pausada. Toque em Retomar quando estiver pronto."
        } else {
            "OCR local ativo em segundo plano. Aguardando cartões de corrida."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(statusTitle)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                if (isPaused) "Retomar" else "Pausar",
                toggleActionIntent
            )
            .addAction(0, "Parar", stopActionIntent)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        scanJob?.cancel()
        captureManager?.close()
        if (MonitorCoordinator.uiState.value.isMonitoringActive) {
            MonitorCoordinator.onServiceStopped("Serviço em segundo plano encerrado pelo sistema Android.")
        }
    }
}
