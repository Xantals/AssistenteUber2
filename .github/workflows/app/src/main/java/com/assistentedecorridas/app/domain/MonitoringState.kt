package com.assistentedecorridas.app.domain

enum class AssistantStatus(val labelPtBr: String) {
    DISABLED("Desativado"),
    WAITING_UBER_DRIVER("Aguardando Uber Driver"),
    MONITORING("Monitorando"),
    CARD_IDENTIFIED("Cartão identificado"),
    SPEAKING("Lendo informações"),
    RECOGNITION_FAILURE("Falha no reconhecimento"),
    PERMISSION_REQUIRED("Permissão necessária")
}

enum class AudioOutputRoute(val labelPtBr: String) {
    PHONE_SPEAKER("Alto-falante do celular"),
    BLUETOOTH_HEADSET("Fone Bluetooth"),
    BLUETOOTH_VEHICLE("Áudio Bluetooth do veículo"),
    WIRED_HEADSET("Fone com fio")
}

data class PermissionStatusSnapshot(
    val mediaProjectionGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val bluetoothConnectGranted: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val cameraGranted: Boolean = false,
    val audioGranted: Boolean = false,
    val overlayGranted: Boolean = false
) {
    val hasMinimumToMonitor: Boolean
        get() = mediaProjectionGranted || accessibilityEnabled
}

data class DiagnosticEvent(
    val timestampMs: Long,
    val source: String,
    val message: String,
    val isError: Boolean = false
)

data class MonitoringUiState(
    val status: AssistantStatus = AssistantStatus.DISABLED,
    val isMonitoringActive: Boolean = false,
    val isPaused: Boolean = false,
    val activeMechanismLabel: String = "Nenhum ativo",
    val audioRoute: AudioOutputRoute = AudioOutputRoute.PHONE_SPEAKER,
    val audioDeviceName: String? = null,
    val permissions: PermissionStatusSnapshot = PermissionStatusSnapshot(),
    val lastIdentifiedCard: RideRequestCard? = null,
    val lastSpokenText: String? = null,
    val lastDiagnosticMessage: String = "Pronto para iniciar o monitoramento.",
    val recentDiagnostics: List<DiagnosticEvent> = emptyList(),
    val availablePtBrVoices: List<String> = emptyList(),
    val captureBlockedWarning: String? = null,
    val isFloatingIconActive: Boolean = false,
    val isDashcamRecording: Boolean = false,
    val dashcamSegmentCount: Int = 0,
    val dashcamCurrentFile: String? = null,
    val dashcamUseFrontCamera: Boolean = true,
    val dashcamLowPower480p: Boolean = true
)
