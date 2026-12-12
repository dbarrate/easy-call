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
    var onReady: (() -> Unit)? = null

    fun available() = SpeechRecognizer.isRecognitionAvailable(ctx)

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var serverRetries = 0
    private var quietRounds = 0
    private var gotSpeech = false

    fun start(done: (List<String>?, Int?) -> Unit) {
        serverRetries = 0
        quietRounds = 0
        begin(done)
    }

    private fun begin(done: (List<String>?, Int?) -> Unit) {
        stop()
        Quiet.set(ctx, true)
        val rec = SpeechRecognizer.createSpeechRecognizer(ctx)
        r = rec
        gotSpeech = false
        var delivered = false
        // Once she has said something and goes quiet for a moment, finish right away instead of waiting.
        val settle = Runnable { if (!delivered) try { rec.stopListening() } catch (_: Exception) { } }
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (delivered) return; delivered = true
                main.removeCallbacks(settle)
                SignalLog.dbg(ctx, "VOICE", "result: ${results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.take(3)}")
                Quiet.set(ctx, false)
                val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (l.isNullOrEmpty()) done(null, SpeechRecognizer.ERROR_NO_MATCH) else done(l, null)
            }
            override fun onError(error: Int) {
                if (delivered) return
                delivered = true
                main.removeCallbacks(settle)
                SignalLog.dbg(ctx, "VOICE", "error $error (gotSpeech=$gotSpeech quietRounds=$quietRounds serverRetries=$serverRetries)")
                // Heard nothing: listen again, up to three rounds in total, without any chime.
                if ((error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH) && !gotSpeech && quietRounds < 2) {
                    quietRounds++
                    stop()
                    main.postDelayed({ begin(done) }, 150)
                    return
                }
                Quiet.set(ctx, false)
                // 11 = the phone's speech service disconnected. Wait a moment and try again.
                if (error == 11 && serverRetries < 3) {
                    serverRetries++
                    stop()
                    main.postDelayed({ begin(done) }, 900)
                    return
                }
                done(null, error)
            }
            override fun onRmsChanged(rmsdB: Float) { onLevel?.invoke(rmsdB) }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let {
                    if (it.isNotBlank()) {
                        gotSpeech = true
                        main.removeCallbacks(settle)
                        main.postDelayed(settle, 1400)
                    }
                    onPartial?.invoke(it)
                }
            }
            override fun onReadyForSpeech(params: Bundle?) { SignalLog.dbg(ctx, "VOICE", "mic ready"); onReady?.invoke() }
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
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4500L)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 5000L)
            )
        } catch (e: Exception) {
            if (!delivered) { delivered = true; done(null, -1) }
        }
    }

    fun stop() { try { r?.destroy() } catch (_: Exception) { }; r = null; Quiet.set(ctx, false) }

    fun cancelRetries() { main.removeCallbacksAndMessages(null) }

    companion object {
        fun errorWords(e: Int?) = when (e) {
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "No internet for voice."
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't hear anything."
            SpeechRecognizer.ERROR_AUDIO -> "Microphone problem."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone is not allowed."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice is busy. Try again."
            11 -> "The voice service kept disconnecting. Restart the phone, or update the Google app."
            null -> ""
            else -> "Voice error $e."
        }
    }
}
