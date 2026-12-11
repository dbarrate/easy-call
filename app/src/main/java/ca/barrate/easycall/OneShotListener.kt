package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Listens once. Calls done(results, null) or done(null, errorCode), exactly one time. */
class OneShotListener(private val ctx: Context) {
    private var r: SpeechRecognizer? = null
    var onLevel: ((Float) -> Unit)? = null
    var onPartial: ((String) -> Unit)? = null

    fun available() = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(done: (List<String>?, Int?) -> Unit) {
        stop()
        val rec = SpeechRecognizer.createSpeechRecognizer(ctx)
        r = rec
        var delivered = false
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (delivered) return; delivered = true
                val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (l.isNullOrEmpty()) done(null, SpeechRecognizer.ERROR_NO_MATCH) else done(l, null)
            }
            override fun onError(error: Int) { if (delivered) return; delivered = true; done(null, error) }
            override fun onRmsChanged(rmsdB: Float) { onLevel?.invoke(rmsdB) }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { onPartial?.invoke(it) }
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try {
            rec.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 4000L)
            )
        } catch (e: Exception) {
            if (!delivered) { delivered = true; done(null, -1) }
        }
    }

    fun stop() { try { r?.destroy() } catch (_: Exception) { }; r = null }

    companion object {
        fun errorWords(e: Int?) = when (e) {
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "No internet for voice."
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't hear anything."
            SpeechRecognizer.ERROR_AUDIO -> "Microphone problem."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone is not allowed."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice is busy. Try again."
            null -> ""
            else -> "Voice error $e."
        }
    }
}
