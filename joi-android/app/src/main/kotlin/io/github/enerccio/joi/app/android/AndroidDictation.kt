package io.github.enerccio.joi.app.android

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import io.github.enerccio.joi.app.voice.DictationError
import io.github.enerccio.joi.app.voice.DictationEvent
import io.github.enerccio.joi.app.voice.Dictating
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.Locale

/**
 * Android's speech recognizer as [Dictating], **on the device** only (`createOnDeviceSpeechRecognizer`, Android 12): no sound leaves the
 * phone, as the iOS app's `requiresOnDeviceRecognition`. A phone that cannot recognize on the device is an error that says so, not a
 * quiet fall back to a recognizer that sends the sound away. The phone's language, else English. Called on the main thread.
 *
 * @param askPermission asks the user for the microphone the first time (the activity's request), true when it is allowed.
 */
class AndroidDictation(
    private val context: Context,
    private val askPermission: suspend () -> Boolean,
) : Dictating {
    private var recognizer: SpeechRecognizer? = null
    private var events: Channel<DictationEvent>? = null
    private var last = ""

    override suspend fun begin(hints: List<String>): ReceiveChannel<DictationEvent> {
        if (!askPermission()) {
            throw DictationError("Joi may not use the microphone: allow it in Settings → Apps → Joi → Permissions.")
        }
        // Android 11 has no on-device recognizer to ask for: only one that may send the sound away, which the app does not use
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            throw DictationError("This phone cannot recognize speech on the device (no sound is sent away, so the app does not use another recognizer).")
        }
        cancel()
        val channel = Channel<DictationEvent>(Channel.UNLIMITED)
        events = channel
        last = ""
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        this.recognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                val text = text(partialResults) ?: return
                last = text
                channel.trySend(DictationEvent.Partial(text))
            }

            override fun onResults(results: Bundle?) {
                channel.trySend(DictationEvent.Final(text(results) ?: last))
                channel.close()
            }

            override fun onError(error: Int) {
                when (error) {
                    // nothing (more) was said: what was heard is the end
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> channel.trySend(DictationEvent.Final(last))
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> channel.trySend(DictationEvent.Failed("Joi may not use the microphone: allow it in Settings → Apps → Joi → Permissions."))
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        channel.trySend(DictationEvent.Failed("The phone cannot recognize ${Locale.getDefault().displayLanguage} on the device: add its offline speech in the phone's settings."))
                    else -> {
                        Log.w("joi", "the recognizer failed: $error")
                        channel.trySend(DictationEvent.Failed("The recognizer stopped ($error)."))
                    }
                }
                channel.close()
            }
        })
        val language = Locale.getDefault().toLanguageTag().ifEmpty { "en-US" }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            // her name, so that it is not heard as another word
            if (hints.isNotEmpty()) putExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(hints))
        }
        recognizer.startListening(intent)
        return channel
    }

    override fun endAudio() {
        recognizer?.stopListening()
    }

    override fun cancel() {
        recognizer?.let {
            it.cancel()
            it.destroy()
        }
        recognizer = null
        events?.close()
        events = null
    }

    private fun text(bundle: Bundle?): String? = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
}
