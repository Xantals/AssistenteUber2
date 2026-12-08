package com.assistentedecorridas.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.assistentedecorridas.app.accessibility.RideAccessibilityService
import com.assistentedecorridas.app.camera.DashcamClip
import com.assistentedecorridas.app.camera.DashcamService
import com.assistentedecorridas.app.camera.LocalDashcamRecorder
import com.assistentedecorridas.app.data.SettingsRepository
import com.assistentedecorridas.app.domain.MonitoringUiState
import com.assistentedecorridas.app.domain.PermissionStatusSnapshot
import com.assistentedecorridas.app.domain.RideFieldType
import com.assistentedecorridas.app.domain.RideRequestCard
import com.assistentedecorridas.app.domain.SpeechSettings
import com.assistentedecorridas.app.overlay.FloatingQuickAccessService
import com.assistentedecorridas.app.service.MonitorCoordinator
import com.assistentedecorridas.app.service.RideMonitorService
import com.assistentedecorridas.app.tts.PtBrSpeechFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val announcer = MonitorCoordinator.initialize(appContext)
    private val speechFormatter = PtBrSpeechFormatter()

    val uiState: StateFlow<MonitoringUiState> = MonitorCoordinator.uiState

    private val _savedClips = MutableStateFlow<List<DashcamClip>>(emptyList())
    val savedClips: StateFlow<List<DashcamClip>> = _savedClips.asStateFlow()

    val settings: StateFlow<SpeechSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SpeechSettings()
    )

    init {
        refreshClips()
        viewModelScope.launch {
            settings.collect { currentSettings ->
                MonitorCoordinator.updateSettings(currentSettings)
            }
        }
        viewModelScope.launch {
            combine(announcer.availableVoices, announcer.audioRoute) { voices, route ->
                voices to route
            }.collect { (voices, route) ->
                MonitorCoordinator.syncRuntimeCapabilities(
                    permissions = buildPermissionSnapshot(uiState.value.permissions.mediaProjectionGranted),
                    voices = voices,
                    audioRoute = route
                )
            }
        }
    }

    fun refreshPermissions(mediaProjectionGranted: Boolean = uiState.value.permissions.mediaProjectionGranted) {
        MonitorCoordinator.syncRuntimeCapabilities(
            permissions = buildPermissionSnapshot(mediaProjectionGranted),
            voices = announcer.availableVoices.value,
            audioRoute = announcer.audioRoute.value
        )
        refreshClips()
    }

    fun refreshClips() {
        _savedClips.value = LocalDashcamRecorder.listSavedClips(appContext)
    }

    fun deleteClip(clip: DashcamClip) {
        runCatching { clip.file.delete() }
        refreshClips()
    }

    fun startMonitoringWithProjection(resultCode: Int, data: Intent) {
        refreshPermissions(mediaProjectionGranted = true)
        val serviceIntent = MonitorCoordinator.startForegroundServiceIntent(appContext, resultCode, data)
        ContextCompat.startForegroundService(appContext, serviceIntent)
    }

    fun pauseMonitoring() {
        val intent = Intent(appContext, RideMonitorService::class.java).apply {
            action = RideMonitorService.ACTION_PAUSE
        }
        appContext.startService(intent)
    }

    fun resumeMonitoring() {
        val intent = Intent(appContext, RideMonitorService::class.java).apply {
            action = RideMonitorService.ACTION_RESUME
        }
        appContext.startService(intent)
    }

    fun stopMonitoring() {
        val intent = Intent(appContext, RideMonitorService::class.java).apply {
            action = RideMonitorService.ACTION_STOP
        }
        appContext.startService(intent)
    }

    fun toggleFloatingIcon() {
        val active = uiState.value.isFloatingIconActive
        val intent = Intent(appContext, FloatingQuickAccessService::class.java).apply {
            action = if (active) FloatingQuickAccessService.ACTION_HIDE else FloatingQuickAccessService.ACTION_SHOW
        }
        appContext.startService(intent)
    }

    fun setDashcamOptions(useFrontCamera: Boolean, lowPower480p: Boolean) {
        MonitorCoordinator.setDashcamOptions(useFrontCamera, lowPower480p)
    }

    fun startDashcam() {
        val state = uiState.value
        val intent = Intent(appContext, DashcamService::class.java).apply {
            action = DashcamService.ACTION_START
            putExtra(DashcamService.EXTRA_USE_FRONT, state.dashcamUseFrontCamera)
            putExtra(DashcamService.EXTRA_LOW_POWER_480P, state.dashcamLowPower480p)
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    fun stopDashcam() {
        val intent = Intent(appContext, DashcamService::class.java).apply {
            action = DashcamService.ACTION_STOP
        }
        appContext.startService(intent)
        refreshClips()
    }

    fun testVoice() {
        MonitorCoordinator.testVoice(settings.value)
    }

    fun testConfiguredSpeechPreview() {
        val sampleValidationCard = RideRequestCard(
            category = "UberX",
            totalFare = 27.78,
            perKmRate = 1.34,
            additionalIncluded = 1.75,
            passengerRating = 4.91,
            ratingCount = 823,
            pickupMinutes = 5,
            pickupDistanceKm = 3.1,
            pickupAddress = "Estr. do Campinho, Campo Grande, Rio de Janeiro",
            tripMinutes = 25,
            tripDistanceKm = 17.6,
            destinationAddress = "Rua Helianto, 234, Guadalupe, Rio de Janeiro"
        )
        val current = settings.value
        val formatted = speechFormatter.formatAnnouncement(sampleValidationCard, current)
        if (formatted.isBlank()) {
            MonitorCoordinator.reportDiagnostic("Configurações", "Nenhum campo selecionado para anunciar.")
            return
        }
        announcer.updateSettings(current.speechRate, current.selectedVoiceName)
        announcer.speak(formatted, current.interruptPreviousReading)
    }

    fun stopCurrentSpeech() {
        MonitorCoordinator.stopCurrentSpeech()
    }

    fun setFieldEnabled(field: RideFieldType, enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setFieldEnabled(field, enabled) }
    }

    fun setFieldPriority(field: RideFieldType, priority: Boolean) {
        viewModelScope.launch { settingsRepository.setFieldPriority(field, priority) }
    }

    fun moveFieldOrder(index: Int, delta: Int) {
        val current = settings.value.fieldOrder.toMutableList()
        val targetIndex = index + delta
        if (index !in current.indices || targetIndex !in current.indices) return
        val item = current.removeAt(index)
        current.add(targetIndex, item)
        viewModelScope.launch { settingsRepository.updateFieldOrder(current) }
    }

    fun setSpeakIntroPrefix(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSpeakIntroPrefix(enabled) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { settingsRepository.setSpeechRate(rate) }
    }

    fun setSelectedVoice(voiceName: String?) {
        viewModelScope.launch { settingsRepository.setSelectedVoice(voiceName) }
    }

    fun setInterruptPreviousReading(interrupt: Boolean) {
        viewModelScope.launch { settingsRepository.setInterruptPreviousReading(interrupt) }
    }

    fun resetSettingsToDefaults() {
        viewModelScope.launch { settingsRepository.resetToDefaults() }
    }

    private fun buildPermissionSnapshot(mediaProjectionGranted: Boolean): PermissionStatusSnapshot {
        val notificationsOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(appContext).areNotificationsEnabled()
        }

        val bluetoothOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val cameraOk = ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val audioOk = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val overlayOk = Settings.canDrawOverlays(appContext)

        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryIgnored = powerManager.isIgnoringBatteryOptimizations(appContext.packageName)

        return PermissionStatusSnapshot(
            mediaProjectionGranted = mediaProjectionGranted,
            notificationsGranted = notificationsOk,
            accessibilityEnabled = RideAccessibilityService.isConnected || isAccessibilityServiceEnabled(),
            bluetoothConnectGranted = bluetoothOk,
            batteryOptimizationIgnored = batteryIgnored,
            cameraGranted = cameraOk,
            audioGranted = audioOk,
            overlayGranted = overlayOk
        )
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponent = "${appContext.packageName}/${RideAccessibilityService::class.java.name}"
        val enabledServices = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { it.equals(expectedComponent, ignoreCase = true) }
    }
}
