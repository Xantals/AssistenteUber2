package com.assistentedecorridas.app.camera

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.assistentedecorridas.app.MainActivity
import com.assistentedecorridas.app.R
import com.assistentedecorridas.app.service.MonitorCoordinator

/**
 * Serviço em Primeiro Plano para gravação local de segurança (Dashcam em blocos de 2 minutos),
 * respeitando permissões e indicadores do sistema Android.
 */
class DashcamService : LifecycleService() {

    companion object {
        const val ACTION_START = "com.assistentedecorridas.app.dashcam.START"
        const val ACTION_STOP = "com.assistentedecorridas.app.dashcam.STOP"
        const val EXTRA_USE_FRONT = "extra_use_front"
        const val EXTRA_LOW_POWER_480P = "extra_low_power_480p"

        private const val CHANNEL_ID = "dashcam_safety_channel"
        private const val NOTIFICATION_ID = 4208
    }

    private var recorder: LocalDashcamRecorder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        recorder = LocalDashcamRecorder(this).apply {
            onSegmentStarted = { fileName, segmentNumber ->
                MonitorCoordinator.onDashcamSegmentUpdated(fileName, segmentNumber)
                updateNotification("Gravando bloco #$segmentNumber (2 min): $fileName")
            }
            onError = { message ->
                MonitorCoordinator.onDashcamError(message)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> {
                val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                val hasAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                if (!hasCamera || !hasAudio) {
                    MonitorCoordinator.onDashcamError("Permissão de câmera ou áudio não concedida.")
                    stopSelf()
                    return START_NOT_STICKY
                }

                val notification = buildNotification("Iniciando gravação local em blocos de 2 min...")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                val useFront = intent.getBooleanExtra(EXTRA_USE_FRONT, true)
                val lowPower = intent.getBooleanExtra(EXTRA_LOW_POWER_480P, true)
                MonitorCoordinator.onDashcamStarted(useFront, lowPower)
                recorder?.start(useFrontCamera = useFront, lowPower480p = lowPower)
            }

            ACTION_STOP -> {
                stopRecordingAndSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopRecordingAndSelf() {
        recorder?.stop()
        MonitorCoordinator.onDashcamStopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.dashcam_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.dashcam_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, DashcamService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Gravação de segurança ativa")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Parar vídeo", stopIntent)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        recorder?.stop()
        MonitorCoordinator.onDashcamStopped()
    }
}
