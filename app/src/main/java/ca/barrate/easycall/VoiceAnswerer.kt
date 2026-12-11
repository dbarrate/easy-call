package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Listens while the phone is ringing and answers when it hears "answer", "yes", "hello"... */
class VoiceAnswerer(
    private val ctx: Context,
    private val onAnswer: () -> Unit,
    private val onDecline: () -> Unit,
    private val endOnly: Boolean = false,   // during a call: only react to "end call" / "hang up"
) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false

    private val answerWords = setOf("answer", "yes", "yeah", "yep", "hello", "hi", "hey", "okay", "ok", "pickup", "pick")
    private val declineWords = setOf("decline", "reject", "ignore", "hangup", "hang")

    fun start() {
        if (running || !SpeechRecognizer.isRecognitionAvailable(ctx)) return
        running = true
        listen()
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
    }

    private fun listen() {
        if (!running) return
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) { check(results); again(300) }
            override fun onPartialResults(partialResults: Bundle?) { check(partialResults) }
            override fun onError(error: Int) {
                again(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500 else 400)
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        try { r.startListening(intent) } catch (_: Exception) { again(1000) }
    }

    private fun again(delayMs: Long) {
        if (!running) return
        handler.postDelayed({ listen() }, delayMs)
    }

    private fun check(b: Bundle?) {
        if (!running) return
        val heard = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        if (endOnly) {
            val said = heard.map { it.lowercase().replace("-", " ") }
            if (said.any { "end call" in it || "end the call" in it || "hang up" in it || "hangup" in it || "end phone call" in it }) {
                running = false
                onDecline()
            }
            return
        }
        val words = heard.flatMap { it.lowercase().split(" ", "-", ",", ".") }.filter { it.isNotBlank() }.toSet()
        when {
            words.any { it in declineWords } -> { running = false; onDecline() }
            words.any { it in answerWords } -> { running = false; onAnswer() }
        }
    }
}
