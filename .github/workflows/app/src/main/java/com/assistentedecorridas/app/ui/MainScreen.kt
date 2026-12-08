package com.assistentedecorridas.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SpeakerPhone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistentedecorridas.app.camera.DashcamClip
import com.assistentedecorridas.app.domain.AssistantStatus
import com.assistentedecorridas.app.domain.AudioOutputRoute
import com.assistentedecorridas.app.domain.MonitoringUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: MonitoringUiState,
    savedClips: List<DashcamClip>,
    onStartMonitoring: () -> Unit,
    onPauseOrResume: () -> Unit,
    onStopMonitoring: () -> Unit,
    onTestVoice: () -> Unit,
    onStopSpeech: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onToggleFloatingIcon: () -> Unit,
    onChangeDashcamOptions: (useFront: Boolean, lowPower480p: Boolean) -> Unit,
    onStartOrStopDashcam: () -> Unit,
    onRefreshClips: () -> Unit,
    onPlayClip: (DashcamClip) -> Unit,
    onDeleteClip: (DashcamClip) -> Unit,
    onOpenUberDriver: () -> Unit
) {
    val statusColor = when (state.status) {
        AssistantStatus.MONITORING, AssistantStatus.CARD_IDENTIFIED, AssistantStatus.SPEAKING -> Color(0xFF15803D)
        AssistantStatus.WAITING_UBER_DRIVER -> Color(0xFFB45309)
        AssistantStatus.RECOGNITION_FAILURE, AssistantStatus.PERMISSION_REQUIRED -> Color(0xFFB91C1C)
        AssistantStatus.DISABLED -> Color(0xFF475569)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Assistente de Corridas",
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Configurações"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        },
        containerColor = Color(0xFFF8FAFC)
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Bloco de estado principal
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Estado atual do monitoramento",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF64748B)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = state.status.labelPtBr,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Mecanismo: ${state.activeMechanismLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF334155)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val audioIcon = when (state.audioRoute) {
                                AudioOutputRoute.BLUETOOTH_HEADSET, AudioOutputRoute.BLUETOOTH_VEHICLE -> Icons.Default.BluetoothAudio
                                AudioOutputRoute.WIRED_HEADSET -> Icons.Default.Headphones
                                AudioOutputRoute.PHONE_SPEAKER -> Icons.Default.SpeakerPhone
                            }
                            Icon(
                                imageVector = audioIcon,
                                contentDescription = null,
                                tint = Color(0xFF334155)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val deviceSuffix = state.audioDeviceName?.let { " ($it)" } ?: ""
                            Text(
                                text = "Saída de áudio: ${state.audioRoute.labelPtBr}$deviceSuffix",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFF334155)
                            )
                        }

                        if (!state.captureBlockedWarning.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = state.captureBlockedWarning,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB91C1C),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Controles operacionais principais
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!state.isMonitoringActive) {
                        Button(
                            onClick = onStartMonitoring,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A))
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("INICIAR MONITORAMENTO", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onPauseOrResume,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (state.isPaused) Color(0xFF15803D) else Color(0xFFB45309)
                                )
                            ) {
                                Icon(
                                    if (state.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (state.isPaused) "RETOMAR" else "PAUSAR MONITORAMENTO",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            OutlinedButton(
                                onClick = onStopMonitoring,
                                modifier = Modifier.height(52.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("PARAR")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onTestVoice,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("TESTAR VOZ")
                        }

                        OutlinedButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CONFIGURAÇÕES")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenUberDriver,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Abrir Uber Driver")
                        }
                        if (state.status == AssistantStatus.SPEAKING) {
                            OutlinedButton(
                                onClick = onStopSpeech,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Interromper fala")
                            }
                        }
                    }
                }
            }

            // Ícone Flutuante + Gravação de Segurança (Dashcam 2 min)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Acesso rápido na tela e Dashcam local (2 min)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        // Ícone flutuante
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!state.permissions.overlayGranted) {
                                OutlinedButton(
                                    onClick = onRequestOverlayPermission,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Layers, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Liberar ícone na tela")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onToggleFloatingIcon,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Layers, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        if (state.isFloatingIconActive) "Ocultar ícone flutuante" else "Mostrar ícone flutuante"
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        // Opções leves de gravação em blocos de 2 minutos
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Usar câmera frontal (cabine)",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = state.dashcamUseFrontCamera,
                                enabled = !state.isDashcamRecording,
                                onCheckedChange = { front ->
                                    onChangeDashcamOptions(front, state.dashcamLowPower480p)
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Modo ultraleve 480p (~13 MB / 2 min)",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = state.dashcamLowPower480p,
                                enabled = !state.isDashcamRecording,
                                onCheckedChange = { lowPower ->
                                    onChangeDashcamOptions(state.dashcamUseFrontCamera, lowPower)
                                }
                            )
                        }

                        Button(
                            onClick = onStartOrStopDashcam,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isDashcamRecording) Color(0xFFB91C1C) else Color(0xFF0F172A)
                            )
                        ) {
                            Icon(
                                if (state.isDashcamRecording) Icons.Default.Stop else Icons.Default.Videocam,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (state.isDashcamRecording) {
                                    "PARAR GRAVAÇÃO (Bloco #${state.dashcamSegmentCount})"
                                } else {
                                    "GRAVAR VÍDEO LOCAL (2 MIN)"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (state.isDashcamRecording && state.dashcamCurrentFile != null) {
                            Text(
                                text = "Gravando agora: ${state.dashcamCurrentFile}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB91C1C),
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Text(
                            text = "Os vídeos são salvos apenas no aparelho a cada 2 minutos (máx. 30 blocos recentes). O Android exibe o indicador verde de câmera ativa na barra superior conforme política do sistema.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF64748B)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Vídeos gravados (${savedClips.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedButton(onClick = onRefreshClips) {
                                Text("Atualizar")
                            }
                        }

                        if (savedClips.isEmpty()) {
                            Text(
                                text = "Nenhum arquivo de 2 minutos gravado ainda.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF64748B)
                            )
                        } else {
                            savedClips.take(6).forEach { clip ->
                                val mb = String.format(Locale("pt", "BR"), "%.1f MB", clip.sizeBytes / (1024.0 * 1024.0))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFFF8FAFC), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = clip.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = mb,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF64748B)
                                        )
                                    }
                                    OutlinedButton(onClick = { onPlayClip(clip) }) {
                                        Text("Abrir")
                                    }
                                    IconButton(onClick = { onDeleteClip(clip) }) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Excluir",
                                            tint = Color(0xFFB91C1C)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Indicador de permissões
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Permissões e integridade",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        PermissionRow("Captura de tela (MediaProjection)", state.permissions.mediaProjectionGranted)
                        PermissionRow("Notificação em segundo plano", state.permissions.notificationsGranted)
                        PermissionRow("Ícone flutuante sobre outros apps", state.permissions.overlayGranted)
                        PermissionRow("Câmera e microfone (Dashcam)", state.permissions.cameraGranted && state.permissions.audioGranted)
                        PermissionRow("Áudio Bluetooth (Android 12+)", state.permissions.bluetoothConnectGranted)
                        PermissionRow("Leitura por Acessibilidade (opcional)", state.permissions.accessibilityEnabled)
                        PermissionRow("Bateria sem restrição", state.permissions.batteryOptimizationIgnored)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!state.permissions.accessibilityEnabled) {
                                OutlinedButton(
                                    onClick = onOpenAccessibilitySettings,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Acessibilidade")
                                }
                            }
                            if (!state.permissions.batteryOptimizationIgnored) {
                                OutlinedButton(
                                    onClick = onRequestBatteryExemption,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Liberar bateria")
                                }
                            }
                        }
                    }
                }
            }

            // Última solicitação identificada
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Última solicitação identificada",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val card = state.lastIdentifiedCard
                        if (card == null) {
                            Text(
                                text = "Nenhuma solicitação identificada nesta sessão.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFF64748B)
                            )
                        } else {
                            Text(
                                text = "${card.category ?: "Categoria não informada"} · R$ ${String.format(Locale("pt", "BR"), "%.2f", card.totalFare ?: 0.0)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A)
                            )
                            card.perKmRate?.let {
                                Text("Estimativa: R$ ${String.format(Locale("pt", "BR"), "%.2f", it)}/km")
                            }
                            card.additionalIncluded?.let {
                                Text("Adicional incluído: R$ ${String.format(Locale("pt", "BR"), "%.2f", it)}")
                            }
                            card.pickupAddress?.let {
                                Text("Embarque: ${card.pickupMinutes ?: "-"} min (${card.pickupDistanceKm ?: "-"} km) — $it")
                            }
                            card.destinationAddress?.let {
                                Text("Destino: ${card.tripMinutes ?: "-"} min (${card.tripDistanceKm ?: "-"} km) — $it")
                            }
                            card.passengerRating?.let {
                                val countStr = card.ratingCount?.let { c -> " ($c)" } ?: ""
                                Text("Passageiro: $it$countStr")
                            }
                            state.lastSpokenText?.let { spoken ->
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                Text(
                                    text = "Anúncio falado: \"$spoken\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF475569)
                                )
                            }
                        }
                    }
                }
            }

            // Diagnóstico do reconhecimento
            item {
                Text(
                    text = "Diagnóstico do reconhecimento",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = state.lastDiagnosticMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF334155)
                )
            }

            items(state.recentDiagnostics.take(8)) { event ->
                val timeStr = SimpleDateFormat("HH:mm:ss", Locale("pt", "BR")).format(Date(event.timestampMs))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "$timeStr · ${event.source}: ${event.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (event.isError) Color(0xFFB91C1C) else Color(0xFF475569)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF334155),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (granted) "Ativa" else "Pendente",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = if (granted) Color(0xFF15803D) else Color(0xFFB45309)
        )
    }
}
