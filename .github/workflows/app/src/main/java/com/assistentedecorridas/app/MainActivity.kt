package com.assistentedecorridas.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.assistentedecorridas.app.accessibility.RideAccessibilityService
import com.assistentedecorridas.app.camera.DashcamClip
import com.assistentedecorridas.app.service.MonitorCoordinator
import com.assistentedecorridas.app.ui.MainScreen
import com.assistentedecorridas.app.ui.MainViewModel
import com.assistentedecorridas.app.ui.SettingsScreen

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                val navController = rememberNavController()
                val uiState by viewModel.uiState.collectAsState()
                val savedClips by viewModel.savedClips.collectAsState()
                val settings by viewModel.settings.collectAsState()

                val mediaProjectionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                        viewModel.startMonitoringWithProjection(result.resultCode, result.data!!)
                    } else {
                        MonitorCoordinator.onPermissionRevokedOrBlocked(
                            "Permissão de captura de tela recusada. O monitoramento não foi iniciado."
                        )
                    }
                }

                val runtimePermissionsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.refreshPermissions()
                    val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
                }

                val dashcamPermissionsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { grants ->
                    viewModel.refreshPermissions()
                    val camOk = grants[Manifest.permission.CAMERA] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    val micOk = grants[Manifest.permission.RECORD_AUDIO] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (camOk && micOk) {
                        viewModel.startDashcam()
                    } else {
                        MonitorCoordinator.onDashcamError("Permissão de câmera e microfone necessária para gravar vídeo local.")
                    }
                }

                LaunchedEffect(Unit) {
                    viewModel.refreshPermissions()
                }

                NavHost(navController = navController, startDestination = "main") {
                    composable("main") {
                        MainScreen(
                            state = uiState,
                            savedClips = savedClips,
                            onStartMonitoring = {
                                val needed = mutableListOf<String>()
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    needed.add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    needed.add(Manifest.permission.BLUETOOTH_CONNECT)
                                }
                                if (needed.isNotEmpty()) {
                                    runtimePermissionsLauncher.launch(needed.toTypedArray())
                                } else {
                                    val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
                                }
                            },
                            onPauseOrResume = {
                                if (uiState.isPaused) {
                                    viewModel.resumeMonitoring()
                                } else {
                                    viewModel.pauseMonitoring()
                                }
                            },
                            onStopMonitoring = { viewModel.stopMonitoring() },
                            onTestVoice = { viewModel.testVoice() },
                            onStopSpeech = { viewModel.stopCurrentSpeech() },
                            onOpenSettings = { navController.navigate("settings") },
                            onOpenAccessibilitySettings = {
                                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            },
                            onRequestBatteryExemption = {
                                requestIgnoreBatteryOptimizations()
                            },
                            onRequestOverlayPermission = {
                                requestOverlayPermission()
                            },
                            onToggleFloatingIcon = {
                                viewModel.toggleFloatingIcon()
                            },
                            onChangeDashcamOptions = { front, lowPower ->
                                viewModel.setDashcamOptions(front, lowPower)
                            },
                            onStartOrStopDashcam = {
                                if (uiState.isDashcamRecording) {
                                    viewModel.stopDashcam()
                                } else {
                                    val needed = mutableListOf(
                                        Manifest.permission.CAMERA,
                                        Manifest.permission.RECORD_AUDIO
                                    )
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        needed.add(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    dashcamPermissionsLauncher.launch(needed.toTypedArray())
                                }
                            },
                            onRefreshClips = { viewModel.refreshClips() },
                            onPlayClip = { clip -> openVideoClip(clip) },
                            onDeleteClip = { clip -> viewModel.deleteClip(clip) },
                            onOpenUberDriver = {
                                openUberDriverApp()
                            }
                        )
                    }

                    composable("settings") {
                        SettingsScreen(
                            settings = settings,
                            availableVoices = uiState.availablePtBrVoices,
                            onBack = { navController.popBackStack() },
                            onToggleField = viewModel::setFieldEnabled,
                            onTogglePriority = viewModel::setFieldPriority,
                            onMoveField = viewModel::moveFieldOrder,
                            onToggleIntro = viewModel::setSpeakIntroPrefix,
                            onChangeSpeechRate = viewModel::setSpeechRate,
                            onSelectVoice = viewModel::setSelectedVoice,
                            onToggleInterrupt = viewModel::setInterruptPreviousReading,
                            onTestConfiguration = viewModel::testConfiguredSpeechPreview,
                            onResetDefaults = viewModel::resetSettingsToDefaults
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(intent) }.onFailure {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }.onFailure {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun openVideoClip(clip: DashcamClip) {
        val uri = FileProvider.getUriForFile(
            this,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            clip.file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }.onFailure {
            MonitorCoordinator.reportDiagnostic("Dashcam", "Nenhum reprodutor de vídeo encontrado.", isError = true)
        }
    }

    private fun openUberDriverApp() {
        val launchIntent = packageManager.getLaunchIntentForPackage(RideAccessibilityService.UBER_DRIVER_PACKAGE)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            MonitorCoordinator.reportDiagnostic(
                "Uber Driver",
                "Aplicativo Uber Driver (com.ubercab.driver) não encontrado neste aparelho.",
                isError = true
            )
        }
    }
}
