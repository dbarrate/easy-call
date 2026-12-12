package ca.barrate.easycall

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService

/**
 * Waits for "Hey Ali" using Vosk, which runs on the phone: no internet, no system chimes.
 * It only knows a few phrases, so it ignores everything else.
 */
class VoskWake(private val ctx: Context, private val onWake: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var service: SpeechService? = null
    private var recognizer: Recognizer? = null
    private var running = false
    private var fired = false

    private val phrases = Regex("\\b(hey|hi|okay|hello) ali\\b")

    fun start() {
        if (running) return
        running = true
        fired = false
        Thread {
            try {
                val model = loadModel() ?: run { SignalLog.dbg(ctx, "VOSK", "no model, can't start"); running = false; return@Thread }
                SignalLog.dbg(ctx, "VOSK", "listening for Hey Ali")
                val rec = Recognizer(model, 16000.0f, "[\"hey ali\", \"hi ali\", \"okay ali\", \"hello ali\", \"[unk]\"]")
                main.post {
                    if (!running) { rec.close(); return@post }
                    try {
                        val s = SpeechService(rec, 16000.0f)
                        recognizer = rec
                        service = s
                        s.startListening(listener)
                    } catch (e: Exception) {
                        rec.close()
                        running = false
                    }
                }
            } catch (e: Throwable) {
                SignalLog.dbg(ctx, "VOSK", "failed to start: ${e.message}")
                running = false
            }
        }.start()
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        try { service?.stop(); service?.shutdown() } catch (_: Exception) { }
        try { recognizer?.close() } catch (_: Exception) { }
        service = null
        recognizer = null
    }

    private fun loadModel(): Model? {
        cached?.let { return it }
        val d = VoskModel.dir(ctx) ?: return null
        return Model(d.absolutePath).also { cached = it }
    }

    private fun check(json: String?, key: String) {
        if (!running || fired || json == null) return
        val text = try { JSONObject(json).optString(key) } catch (_: Exception) { "" }
        if (phrases.containsMatchIn(text)) {
            fired = true
            SignalLog.dbg(ctx, "VOSK", "heard wake phrase: '$text'")
            main.post { stop(); onWake() }
        }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) = check(hypothesis, "partial")
        override fun onResult(hypothesis: String?) = check(hypothesis, "text")
        override fun onFinalResult(hypothesis: String?) = check(hypothesis, "text")
        override fun onError(exception: Exception?) {
            if (!running) return
            SignalLog.dbg(ctx, "VOSK", "error ${exception?.message}")
            main.postDelayed({ if (running) { val s = service; try { s?.stop(); s?.startListening(this) } catch (_: Exception) { } } }, 1500)
        }
        override fun onTimeout() {}
    }

    companion object {
        @Volatile private var cached: Model? = null
        fun available(ctx: Context) = VoskModel.ready(ctx)
    }
}
