package dev.tara.app.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.tara.app.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Listens while the microphone button is on, and only then. On-device recognition is used wherever the phone has it. */
class Ear(private val context: Context, private val store: Store) {
    private var mic: SpeechRecognizer? = null
    private val listening = MutableStateFlow(false)
    val on: StateFlow<Boolean> get() = listening
    private val loud = MutableStateFlow(0f)
    val level: StateFlow<Float> get() = loud

    val allowed get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val able get() = SpeechRecognizer.isRecognitionAvailable(context) || local
    /** True when speech can be understood without leaving the phone. */
    val local get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun start(heard: (String, Boolean) -> Unit, failed: (String) -> Unit) = listen(local, heard, failed)

    private fun listen(near: Boolean, heard: (String, Boolean) -> Unit, failed: (String) -> Unit) {
        stop()
        val r = if (near && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
        mic = r
        var last = ""
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { listening.value = true }
            override fun onRmsChanged(db: Float) { loud.value = ((db + 2) / 12).coerceIn(0f, 1f) }
            override fun onPartialResults(b: Bundle?) { best(b)?.let { last = it; heard(it, false) } }
            override fun onResults(b: Bundle?) { val t = best(b) ?: last; end(); if (t.isNotBlank()) heard(t, true) else failed("Tara didn't catch that. Try again a little closer.") }
            override fun onError(code: Int) {
                if (mic !== r) return
                end()
                // The language isn't downloaded for on-device use yet, so fall back to the phone's normal recogniser.
                if (near && code in setOf(12, 13, 14) && SpeechRecognizer.isRecognitionAvailable(context)) { listen(false, heard, failed); return }
                if (last.isNotBlank() && code in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_CLIENT)) { heard(last, true); return }
                failed(when (code) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Tara didn't hear anything."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "This phone's voice typing needs the internet right now."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Voice typing needs the microphone."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The microphone is busy. Try again in a moment."
                    12, 13 -> "This phone can't understand that language yet. Change it in Settings."
                    else -> "Voice typing stopped unexpectedly. Try again."
                })
            }
            private fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { loud.value = 0f }
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        val lang = store.prefs.value.language
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1))
        listening.value = true
    }

    /** Finishes the sentence so far instead of throwing it away. */
    fun finish() { mic?.stopListening() }
    fun stop() { mic?.let { it.cancel(); it.destroy() }; mic = null; listening.value = false; loud.value = 0f }
    private fun end() { mic?.destroy(); mic = null; listening.value = false; loud.value = 0f }
}

