package com.assistentedecorridas.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistentedecorridas.app.domain.RideFieldType
import com.assistentedecorridas.app.domain.SpeechSettings
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: SpeechSettings,
    availableVoices: List<String>,
    onBack: () -> Unit,
    onToggleField: (RideFieldType, Boolean) -> Unit,
    onTogglePriority: (RideFieldType, Boolean) -> Unit,
    onMoveField: (Int, Int) -> Unit,
    onToggleIntro: (Boolean) -> Unit,
    onChangeSpeechRate: (Float) -> Unit,
    onSelectVoice: (String?) -> Unit,
    onToggleInterrupt: (Boolean) -> Unit,
    onTestConfiguration: () -> Unit,
    onResetDefaults: () -> Unit
) {
    var voiceMenuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Configurações da Leitura", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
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
            // Controles gerais de voz e comportamento
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Preferências de fala e áudio",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Falar \"Nova solicitação\" antes dos dados",
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = settings.speakIntroPrefix,
                                onCheckedChange = onToggleIntro
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Interromper leitura anterior se chegar nova corrida",
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = settings.interruptPreviousReading,
                                onCheckedChange = onToggleInterrupt
                            )
                        }

                        Column {
                            Text(
                                text = "Velocidade da fala: ${String.format(Locale("pt", "BR"), "%.2fx", settings.speechRate)}",
                                fontWeight = FontWeight.Medium
                            )
                            Slider(
                                value = settings.speechRate,
                                onValueChange = onChangeSpeechRate,
                                valueRange = 0.7f..1.6f
                            )
                        }

                        ExposedDropdownMenuBox(
                            expanded = voiceMenuExpanded,
                            onExpandedChange = { voiceMenuExpanded = !voiceMenuExpanded }
                        ) {
                            OutlinedTextField(
                                value = settings.selectedVoiceName ?: "Voz padrão Português (Brasil)",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Voz em Português do Brasil") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceMenuExpanded) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = voiceMenuExpanded,
                                onDismissRequest = { voiceMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Voz padrão do sistema (pt-BR)") },
                                    onClick = {
                                        onSelectVoice(null)
                                        voiceMenuExpanded = false
                                    }
                                )
                                availableVoices.forEach { voiceName ->
                                    DropdownMenuItem(
                                        text = { Text(voiceName) },
                                        onClick = {
                                            onSelectVoice(voiceName)
                                            voiceMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onTestConfiguration,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Testar configuração")
                            }
                            OutlinedButton(
                                onClick = onResetDefaults,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Restaurar padrão")
                            }
                        }
                    }
                }
            }

            item {
                Column {
                    Text(
                        text = "Campos lidos e ordem personalizada",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Marque o que deseja ouvir, use a estrela para campos prioritários e as setas para definir a ordem.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF64748B)
                    )
                }
            }

            itemsIndexed(settings.fieldOrder, key = { _, item -> item.key }) { index, field ->
                val enabled = field in settings.enabledFields
                val isPriority = field in settings.priorityFields

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = enabled,
                            onCheckedChange = { onToggleField(field, it) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${index + 1}. ${field.labelPtBr}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (enabled) FontWeight.Medium else FontWeight.Normal,
                                color = if (enabled) Color(0xFF0F172A) else Color(0xFF94A3B8)
                            )
                            if (isPriority) {
                                Text(
                                    text = "Prioritário na leitura",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFB45309)
                                )
                            }
                        }
                        IconButton(onClick = { onTogglePriority(field, !isPriority) }) {
                            Icon(
                                imageVector = if (isPriority) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = "Prioridade",
                                tint = if (isPriority) Color(0xFFD97706) else Color(0xFF94A3B8)
                            )
                        }
                        IconButton(
                            onClick = { onMoveField(index, -1) },
                            enabled = index > 0
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Subir")
                        }
                        IconButton(
                            onClick = { onMoveField(index, 1) },
                            enabled = index < settings.fieldOrder.lastIndex
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Descer")
                        }
                    }
                }
            }
        }
    }
}
