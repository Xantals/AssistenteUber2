package com.assistentedecorridas.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.assistentedecorridas.app.domain.AudioOutputRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class AudioRouteState(
    val route: AudioOutputRoute = AudioOutputRoute.PHONE_SPEAKER,
    val deviceName: String? = null
)

class VoiceAnnouncer(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var currentSpeechRate = 1.08f
    private var selectedVoiceName: String? = null
    private var activeFocusRequest: AudioFocusRequest? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<String>>(emptyList())
    val availableVoices: StateFlow<List<String>> = _availableVoices.asStateFlow()

    private val _audioRoute = MutableStateFlow(AudioRouteState())
    val audioRoute: StateFlow<AudioRouteState> = _audioRoute.asStateFlow()

    var onTtsError: ((String) -> Unit)? = null
    var onBluetoothDisconnected: (() -> Unit)? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshAudioRoute()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val hadBluetooth = removedDevices.any { isBluetoothDevice(it.type) }
            refreshAudioRoute()
            if (hadBluetooth && !isBluetoothConnected()) {
                onBluetoothDisconnected?.invoke()
            }
        }
    }

    init {
        refreshAudioRoute()
        audioManager.registerAudioDeviceCallback(deviceCallback, null)
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val ptBr = Locale("pt", "BR")
                val langResult = tts?.setLanguage(ptBr)
                if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    isTtsReady = false
                    onTtsError?.invoke("Idioma Português (Brasil) não disponível no motor TTS do aparelho.")
                } else {
                    isTtsReady = true
                    tts?.setSpeechRate(currentSpeechRate)
                    loadPtBrVoices()
                    applySelectedVoice(selectedVoiceName)
                }
            } else {
                isTtsReady = false
                onTtsError?.invoke("Falha ao inicializar o motor de voz TextToSpeech (código $status).")
            }
        }

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                _isSpeaking.value = false
                abandonAudioFocus()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _isSpeaking.value = false
                abandonAudioFocus()
                onTtsError?.invoke("Erro durante a reprodução de voz.")
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                _isSpeaking.value = false
                abandonAudioFocus()
                onTtsError?.invoke("Erro na leitura por voz (código $errorCode).")
            }
        })
    }

    private fun loadPtBrVoices() {
        val voices = tts?.voices
            ?.filter { it.locale.language.equals("pt", ignoreCase = true) }
            ?.sortedWith(compareByDescending<Voice> { it.locale.country.equals("BR", ignoreCase = true) }.thenBy { it.name })
            ?.map { it.name }
            ?: emptyList()
        _availableVoices.value = voices
    }

    fun updateSettings(speechRate: Float, voiceName: String?) {
        currentSpeechRate = speechRate.coerceIn(0.6f, 2.0f)
        selectedVoiceName = voiceName
        if (isTtsReady) {
            tts?.setSpeechRate(currentSpeechRate)
            applySelectedVoice(voiceName)
        }
    }

    private fun applySelectedVoice(voiceName: String?) {
        if (voiceName.isNullOrBlank()) return
        val match = tts?.voices?.firstOrNull { it.name == voiceName }
        if (match != null) {
            tts?.voice = match
        }
    }

    fun speak(text: String, interruptPrevious: Boolean = true): Boolean {
        if (text.isBlank()) return false
        if (!isTtsReady || tts == null) {
            onTtsError?.invoke("Motor de voz ainda não está pronto.")
            return false
        }

        requestTransientDuckFocus()

        val queueMode = if (interruptPrevious) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val utteranceId = UUID.randomUUID().toString()
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        }

        val result = tts?.speak(text, queueMode, params, utteranceId) ?: TextToSpeech.ERROR
        if (result == TextToSpeech.ERROR) {
            abandonAudioFocus()
            onTtsError?.invoke("Não foi possível enviar o anúncio ao TextToSpeech.")
            return false
        }
        return true
    }

    fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
        abandonAudioFocus()
    }

    fun refreshAudioRoute() {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val btDevice = outputs.firstOrNull { isBluetoothDevice(it.type) }
        if (btDevice != null) {
            val name = btDevice.productName?.toString()?.trim()
            val isVehicle = isLikelyVehicleBluetooth(name)
            _audioRoute.value = AudioRouteState(
                route = if (isVehicle) AudioOutputRoute.BLUETOOTH_VEHICLE else AudioOutputRoute.BLUETOOTH_HEADSET,
                deviceName = name?.takeIf { it.isNotBlank() }
            )
            return
        }

        val wiredDevice = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        if (wiredDevice != null) {
            _audioRoute.value = AudioRouteState(
                route = AudioOutputRoute.WIRED_HEADSET,
                deviceName = wiredDevice.productName?.toString()?.trim()
            )
            return
        }

        _audioRoute.value = AudioRouteState(
            route = AudioOutputRoute.PHONE_SPEAKER,
            deviceName = null
        )
    }

    private fun isBluetoothConnected(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { isBluetoothDevice(it.type) }
    }

    private fun isBluetoothDevice(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
                type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                ))
    }

    private fun isLikelyVehicleBluetooth(deviceName: String?): Boolean {
        if (deviceName.isNullOrBlank()) return false
        val lower = deviceName.lowercase(Locale.ROOT)
        val vehicleHints = listOf(
            "car", "auto", "sync", "mylink", "uconnect", "media",
            "vw", "fiat", "chevrolet", "hyundai", "toyota", "honda",
            "renault", "jeep", "ford", "nissan", "multimidia", "multimídia"
        )
        return vehicleHints.any { lower.contains(it) }
    }

    private fun requestTransientDuckFocus() {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        tts?.setAudioAttributes(attributes)

        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    stopSpeaking()
                }
            }
            .build()

        activeFocusRequest = focusRequest
        audioManager.requestAudioFocus(focusRequest)
    }

    private fun abandonAudioFocus() {
        activeFocusRequest?.let {
            audioManager.abandonAudioFocusRequest(it)
            activeFocusRequest = null
        }
    }

    fun release() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        stopSpeaking()
        tts?.shutdown()
        tts = null
        isTtsReady = false
    }
}
