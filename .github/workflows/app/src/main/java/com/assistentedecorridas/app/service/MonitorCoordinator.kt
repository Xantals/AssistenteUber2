package com.assistentedecorridas.app.service

import android.content.Context
import android.content.Intent
import com.assistentedecorridas.app.accessibility.RideAccessibilityService
import com.assistentedecorridas.app.domain.AssistantStatus
import com.assistentedecorridas.app.domain.DetectionSource
import com.assistentedecorridas.app.domain.DiagnosticEvent
import com.assistentedecorridas.app.domain.MonitoringUiState
import com.assistentedecorridas.app.domain.ParseResult
import com.assistentedecorridas.app.domain.PermissionStatusSnapshot
import com.assistentedecorridas.app.domain.SpeechSettings
import com.assistentedecorridas.app.parser.DuplicateGuard
import com.assistentedecorridas.app.parser.RideCardParser
import com.assistentedecorridas.app.tts.PtBrSpeechFormatter
import com.assistentedecorridas.app.tts.VoiceAnnouncer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Coordenador central de estado em tempo real entre o Serviço em Primeiro Plano,
 * AccessibilityService (somente leitura), OCR, Antiduplicidade e Interface Jetpack Compose.
 */
object MonitorCoordinator {

    private val _uiState = MutableStateFlow(MonitoringUiState())
    val uiState: StateFlow<MonitoringUiState> = _uiState.asStateFlow()

    private val parser = RideCardParser()
    private val duplicateGuard = DuplicateGuard()
    private val speechFormatter = PtBrSpeechFormatter()

    @Volatile
    private var currentSettings: SpeechSettings = SpeechSettings()

    @Volatile
    private var announcer: VoiceAnnouncer? = null

    @Volatile
    private var hasMediaProjectionGrant = false

    fun initialize(context: Context): VoiceAnnouncer {
        val existing = announcer
        if (existing != null) return existing
        val created = VoiceAnnouncer(context.applicationContext).apply {
            onTtsError = { message ->
                reportDiagnostic("Voz/TTS", message, isError = true)
                _uiState.update { it.copy(status = AssistantStatus.RECOGNITION_FAILURE) }
            }
            onBluetoothDisconnected = {
                reportDiagnostic("Áudio", "Bluetooth desconectado. Leitura direcionada ao alto-falante.", isError = false)
            }
        }
        announcer = created
        return created
    }

    fun updateSettings(settings: SpeechSettings) {
        currentSettings = settings
        announcer?.updateSettings(settings.speechRate, settings.selectedVoiceName)
    }

    fun syncRuntimeCapabilities(
        permissions: PermissionStatusSnapshot,
        voices: List<String>,
        audioRoute: com.assistentedecorridas.app.tts.AudioRouteState
    ) {
        hasMediaProjectionGrant = permissions.mediaProjectionGranted
        _uiState.update { state ->
            val mechanism = when {
                state.isMonitoringActive && permissions.mediaProjectionGranted && permissions.accessibilityEnabled ->
                    "OCR (MediaProjection) + Acessibilidade"
                state.isMonitoringActive && permissions.mediaProjectionGranted ->
                    "OCR Local (MediaProjection)"
                state.isMonitoringActive && permissions.accessibilityEnabled ->
                    "Leitura de Interface (Acessibilidade)"
                else -> "Nenhum ativo"
            }
            state.copy(
                permissions = permissions,
                availablePtBrVoices = voices,
                audioRoute = audioRoute.route,
                audioDeviceName = audioRoute.deviceName,
                activeMechanismLabel = mechanism
            )
        }
    }

    fun onServiceStarted(hasMediaProjection: Boolean) {
        duplicateGuard.reset()
        hasMediaProjectionGrant = hasMediaProjection
        val mechanism = when {
            hasMediaProjection && RideAccessibilityService.isConnected -> "OCR (MediaProjection) + Acessibilidade"
            hasMediaProjection -> "OCR Local (MediaProjection)"
            RideAccessibilityService.isConnected -> "Leitura de Interface (Acessibilidade)"
            else -> "Permissão necessária"
        }
        val initialStatus = if (hasMediaProjection || RideAccessibilityService.isConnected) {
            AssistantStatus.MONITORING
        } else {
            AssistantStatus.PERMISSION_REQUIRED
        }
        _uiState.update {
            it.copy(
                isMonitoringActive = initialStatus != AssistantStatus.PERMISSION_REQUIRED,
                isPaused = false,
                status = initialStatus,
                activeMechanismLabel = mechanism,
                captureBlockedWarning = null
            )
        }
        reportDiagnostic("Monitoramento", "Serviço ativo ($mechanism).")
    }

    fun onServicePaused() {
        announcer?.stopSpeaking()
        _uiState.update {
            it.copy(
                isPaused = true,
                status = AssistantStatus.WAITING_UBER_DRIVER,
                lastDiagnosticMessage = "Monitoramento pausado pelo usuário."
            )
        }
        reportDiagnostic("Monitoramento", "Monitoramento pausado.")
    }

    fun onServiceResumed() {
        duplicateGuard.reset()
        _uiState.update {
            it.copy(
                isPaused = false,
                status = AssistantStatus.MONITORING,
                lastDiagnosticMessage = "Monitoramento retomado."
            )
        }
        reportDiagnostic("Monitoramento", "Monitoramento retomado.")
    }

    fun onServiceStopped(reason: String = "Monitoramento encerrado.") {
        announcer?.stopSpeaking()
        duplicateGuard.reset()
        _uiState.update {
            it.copy(
                isMonitoringActive = false,
                isPaused = false,
                status = AssistantStatus.DISABLED,
                activeMechanismLabel = "Nenhum ativo",
                lastDiagnosticMessage = reason
            )
        }
        reportDiagnostic("Monitoramento", reason)
    }

    fun onPermissionRevokedOrBlocked(message: String) {
        announcer?.stopSpeaking()
        _uiState.update {
            it.copy(
                isMonitoringActive = false,
                isPaused = false,
                status = AssistantStatus.PERMISSION_REQUIRED,
                activeMechanismLabel = "Bloqueado / Sem permissão",
                captureBlockedWarning = message,
                lastDiagnosticMessage = message
            )
        }
        reportDiagnostic("Permissão", message, isError = true)
    }

    fun onAccessibilityConnectionChanged(connected: Boolean) {
        val current = _uiState.value
        _uiState.update {
            it.copy(
                permissions = it.permissions.copy(accessibilityEnabled = connected)
            )
        }
        if (!connected && current.isMonitoringActive && !hasMediaProjectionGrant) {
            onPermissionRevokedOrBlocked("Serviço de Acessibilidade desativado. Reative ou use Captura de Tela.")
        } else {
            reportDiagnostic(
                "Acessibilidade",
                if (connected) "Leitura de interface conectada." else "Leitura de interface desconectada."
            )
        }
    }

    fun shouldProcessAccessibilityEvents(): Boolean {
        val state = _uiState.value
        return state.isMonitoringActive && !state.isPaused
    }

    fun onNoCardDetected(reason: String) {
        duplicateGuard.onNoCardDetected()
        _uiState.update { state ->
            if (!state.isMonitoringActive || state.isPaused) state
            else if (state.status == AssistantStatus.SPEAKING) state
            else state.copy(
                status = AssistantStatus.MONITORING,
                lastDiagnosticMessage = reason
            )
        }
    }

    fun onAccessibilityTextSnapshot(rawText: String) {
        processRecognizedText(
            rawText = rawText,
            source = DetectionSource.ACCESSIBILITY_TREE,
            hasVisualWhiteCard = true
        )
    }

    fun onOcrTextSnapshot(rawText: String, hasVisualWhiteCard: Boolean) {
        processRecognizedText(
            rawText = rawText,
            source = DetectionSource.MEDIA_PROJECTION_OCR,
            hasVisualWhiteCard = hasVisualWhiteCard
        )
    }

    private fun processRecognizedText(
        rawText: String,
        source: DetectionSource,
        hasVisualWhiteCard: Boolean
    ) {
        val state = _uiState.value
        if (!state.isMonitoringActive || state.isPaused) return

        when (val result = parser.parse(rawText, source, hasVisualWhiteCard)) {
            is ParseResult.Rejected -> {
                duplicateGuard.onNoCardDetected()
                _uiState.update {
                    it.copy(
                        status = if (it.status == AssistantStatus.SPEAKING) AssistantStatus.SPEAKING else AssistantStatus.MONITORING,
                        lastDiagnosticMessage = result.reason
                    )
                }
            }

            is ParseResult.ValidCard -> {
                val card = result.card
                val shouldSpeak = duplicateGuard.shouldAnnounce(card)
                if (!shouldSpeak) {
                    return
                }

                val announcement = speechFormatter.formatAnnouncement(card, currentSettings)
                if (announcement.isBlank()) {
                    reportDiagnostic("Parser", "Cartão identificado, mas todos os campos selecionados estão desativados ou ausentes.")
                    return
                }

                _uiState.update {
                    it.copy(
                        status = AssistantStatus.CARD_IDENTIFIED,
                        lastIdentifiedCard = card,
                        lastSpokenText = announcement,
                        lastDiagnosticMessage = "Cartão validado (${card.category ?: "Corrida"} • R$ ${String.format("%.2f", card.totalFare)})."
                    )
                }
                reportDiagnostic("Cartão", "Nova solicitação identificada e validada via ${source.name}.")

                val spoke = announcer?.speak(announcement, currentSettings.interruptPreviousReading) == true
                if (spoke) {
                    _uiState.update { it.copy(status = AssistantStatus.SPEAKING) }
                } else {
                    _uiState.update { it.copy(status = AssistantStatus.RECOGNITION_FAILURE) }
                }
            }
        }
    }

    fun testVoice(settings: SpeechSettings) {
        val sampleText = if (settings.speakIntroPrefix) {
            "Nova solicitação. Teste de áudio do Assistente de Corridas. Vinte e sete reais e setenta e oito centavos. Um real e trinta e quatro por quilômetro."
        } else {
            "Teste de áudio do Assistente de Corridas. Vinte e sete reais e setenta e oito centavos."
        }
        announcer?.updateSettings(settings.speechRate, settings.selectedVoiceName)
        val ok = announcer?.speak(sampleText, interruptPrevious = true) ?: false
        if (ok) {
            reportDiagnostic("Voz/TTS", "Teste de voz reproduzido.")
        }
    }

    fun stopCurrentSpeech() {
        announcer?.stopSpeaking()
        _uiState.update { state ->
            state.copy(
                status = if (state.isMonitoringActive && !state.isPaused) AssistantStatus.MONITORING else state.status
            )
        }
    }

    fun reportDiagnostic(source: String, message: String, isError: Boolean = false) {
        val event = DiagnosticEvent(
            timestampMs = System.currentTimeMillis(),
            source = source,
            message = message,
            isError = isError
        )
        _uiState.update { state ->
            state.copy(
                lastDiagnosticMessage = message,
                recentDiagnostics = (listOf(event) + state.recentDiagnostics).take(25)
            )
        }
    }

    fun onFloatingIconChanged(visible: Boolean) {
        _uiState.update { it.copy(isFloatingIconActive = visible) }
    }

    fun setDashcamOptions(useFrontCamera: Boolean, lowPower480p: Boolean) {
        _uiState.update {
            it.copy(
                dashcamUseFrontCamera = useFrontCamera,
                dashcamLowPower480p = lowPower480p
            )
        }
    }

    fun onDashcamStarted(useFrontCamera: Boolean, lowPower480p: Boolean) {
        _uiState.update {
            it.copy(
                isDashcamRecording = true,
                dashcamSegmentCount = 0,
                dashcamCurrentFile = null,
                dashcamUseFrontCamera = useFrontCamera,
                dashcamLowPower480p = lowPower480p
            )
        }
        reportDiagnostic("Dashcam", "Gravação local iniciada em blocos de 2 minutos.")
    }

    fun onDashcamSegmentUpdated(fileName: String, segmentNumber: Int) {
        _uiState.update {
            it.copy(
                isDashcamRecording = true,
                dashcamSegmentCount = segmentNumber,
                dashcamCurrentFile = fileName
            )
        }
        reportDiagnostic("Dashcam", "Bloco #$segmentNumber salvo: $fileName")
    }

    fun onDashcamStopped() {
        val wasRecording = _uiState.value.isDashcamRecording
        _uiState.update {
            it.copy(
                isDashcamRecording = false,
                dashcamCurrentFile = null
            )
        }
        if (wasRecording) {
            reportDiagnostic("Dashcam", "Gravação local encerrada.")
        }
    }

    fun onDashcamError(message: String) {
        _uiState.update {
            it.copy(
                isDashcamRecording = false,
                dashcamCurrentFile = null
            )
        }
        reportDiagnostic("Dashcam", message, isError = true)
    }

    fun startForegroundServiceIntent(context: Context, resultCode: Int, projectionData: Intent?): Intent {
        return Intent(context, RideMonitorService::class.java).apply {
            action = RideMonitorService.ACTION_START
            putExtra(RideMonitorService.EXTRA_RESULT_CODE, resultCode)
            putExtra(RideMonitorService.EXTRA_PROJECTION_DATA, projectionData)
        }
    }
}
