package com.assistentedecorridas.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.assistentedecorridas.app.domain.RideFieldType
import com.assistentedecorridas.app.domain.SpeechSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "assistente_corridas_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ENABLED_FIELDS = stringPreferencesKey("enabled_fields")
        val FIELD_ORDER = stringPreferencesKey("field_order")
        val PRIORITY_FIELDS = stringPreferencesKey("priority_fields")
        val SPEAK_INTRO = booleanPreferencesKey("speak_intro_prefix")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SELECTED_VOICE = stringPreferencesKey("selected_voice_name")
        val INTERRUPT_PREVIOUS = booleanPreferencesKey("interrupt_previous_reading")
    }

    val settingsFlow: Flow<SpeechSettings> = context.settingsDataStore.data.map { prefs ->
        val enabledRaw = prefs[Keys.ENABLED_FIELDS]
        val enabled = if (enabledRaw == null) {
            RideFieldType.CONFIGURABLE_TWELVE.toSet()
        } else if (enabledRaw.isBlank()) {
            emptySet()
        } else {
            enabledRaw.split(",").mapNotNull { RideFieldType.fromKey(it) }.toSet()
        }

        val orderRaw = prefs[Keys.FIELD_ORDER]
        val order = if (orderRaw.isNullOrBlank()) {
            RideFieldType.DEFAULT_ORDER
        } else {
            val parsed = orderRaw.split(",").mapNotNull { RideFieldType.fromKey(it) }
            val missing = RideFieldType.DEFAULT_ORDER.filterNot { it in parsed }
            parsed + missing
        }

        val priorityRaw = prefs[Keys.PRIORITY_FIELDS]
        val priorities = if (priorityRaw == null) {
            setOf(
                RideFieldType.TOTAL_FARE,
                RideFieldType.PER_KM_RATE,
                RideFieldType.DESTINATION_ADDRESS
            )
        } else if (priorityRaw.isBlank()) {
            emptySet()
        } else {
            priorityRaw.split(",").mapNotNull { RideFieldType.fromKey(it) }.toSet()
        }

        SpeechSettings(
            enabledFields = enabled,
            fieldOrder = order,
            priorityFields = priorities,
            speakIntroPrefix = prefs[Keys.SPEAK_INTRO] ?: true,
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.08f,
            selectedVoiceName = prefs[Keys.SELECTED_VOICE]?.takeIf { it.isNotBlank() },
            interruptPreviousReading = prefs[Keys.INTERRUPT_PREVIOUS] ?: true
        )
    }

    suspend fun setFieldEnabled(field: RideFieldType, enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            val current = parseSet(prefs[Keys.ENABLED_FIELDS], RideFieldType.CONFIGURABLE_TWELVE.toSet())
            val updated = if (enabled) current + field else current - field
            prefs[Keys.ENABLED_FIELDS] = updated.joinToString(",") { it.key }
        }
    }

    suspend fun setFieldPriority(field: RideFieldType, priority: Boolean) {
        context.settingsDataStore.edit { prefs ->
            val defaultPriorities = setOf(
                RideFieldType.TOTAL_FARE,
                RideFieldType.PER_KM_RATE,
                RideFieldType.DESTINATION_ADDRESS
            )
            val current = parseSet(prefs[Keys.PRIORITY_FIELDS], defaultPriorities)
            val updated = if (priority) current + field else current - field
            prefs[Keys.PRIORITY_FIELDS] = updated.joinToString(",") { it.key }
        }
    }

    suspend fun updateFieldOrder(newOrder: List<RideFieldType>) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.FIELD_ORDER] = newOrder.joinToString(",") { it.key }
        }
    }

    suspend fun setSpeakIntroPrefix(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SPEAK_INTRO] = enabled
        }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.8f)
        }
    }

    suspend fun setSelectedVoice(voiceName: String?) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SELECTED_VOICE] = voiceName.orEmpty()
        }
    }

    suspend fun setInterruptPreviousReading(interrupt: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.INTERRUPT_PREVIOUS] = interrupt
        }
    }

    suspend fun resetToDefaults() {
        context.settingsDataStore.edit { it.clear() }
    }

    private fun parseSet(raw: String?, default: Set<RideFieldType>): Set<RideFieldType> {
        if (raw == null) return default
        if (raw.isBlank()) return emptySet()
        return raw.split(",").mapNotNull { RideFieldType.fromKey(it) }.toSet()
    }
}
