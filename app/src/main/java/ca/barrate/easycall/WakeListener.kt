package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Listens over and over while the main screen is open. When it hears "Hey Ali" (or "Hi Ali", "Okay Ali")
 * it stops and calls onWake with everything she said after it (maybe empty).
 */
class WakeListener(private val ctx: Context, private val onWake: (rest: String) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var running = false
    private var fired = false

    private val wake = Regex("^(?:(?:um|uh|so|well|oh)[ ,.]+)?(hey|hi|okay|ok)[ ,.]+(ali|allie|ally|alli|aly)\\b[ ,.]*")

    fun available() = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start() {
        if (running || !available()) return
        running = true
        fired = false
        listen()
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try { rec?.destroy() } catch (_: Exception) { }
        rec = null
    }

    private fun listen() {
        if (!running) return
        try { rec?.destroy() } catch (_: Exception) { }
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) { check(results); again(400) }
            override fun onPartialResults(partialResults: Bundle?) { check(partialResults) }
            override fun onError(error: Int) {
                again(when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1500
                    11 -> 1200
                    else -> 500
                })
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try {
            r.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            )
        } catch (_: Exception) { again(1500) }
    }

    private fun again(ms: Long) {
        if (!running) return
        handler.postDelayed({ listen() }, ms)
    }

    private fun check(b: Bundle?) {
        if (!running || fired) return
        val heard = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        for (h in heard) {
            val t = h.lowercase().trim()
            val m = wake.find(t) ?: continue
            fired = true
            SignalLog.dbg(ctx, "HEYALI", "wake matched in: '$t'")
            val rest = t.substring(m.range.last + 1).trim()
            stop()
            onWake(rest)
            return
        }
    }
}
