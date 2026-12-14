package ca.barrate.easycall

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService

/**
 * Listens once, on the phone, for a short command like "go home" or "phone". Works from a background service
 * (Google's speech service often refuses to). It only knows the command words and her app names.
 */
class VoskCommand(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var service: SpeechService? = null
    private var recognizer: Recognizer? = null
    private var done: ((String) -> Unit)? = null
    private var heardSoFar = ""
    private val settle = Runnable { finish(heardSoFar) }

    fun listen(extraWords: List<String>, timeoutMs: Long, cb: (String) -> Unit) {
        done = cb
        heardSoFar = ""
        Thread {
            try {
                val model = VoskWake.sharedModel(ctx)
                if (model == null) { main.post { finish("") }; return@Thread }
                val phrases = linkedSetOf("home", "go home", "take me home", "go back", "phone", "call", "text", "text messages", "messages",
                    "apps", "app", "facebook", "instagram", "youtube", "email", "mail", "banking", "bank", "settings", "[unk]")
                for (w in extraWords) { val l = w.lowercase().trim(); if (l.length >= 3) { phrases.add(l); phrases.add("open $l") } }
                val rec = Recognizer(model, 16000.0f, JSONArray(phrases.toList()).toString())
                main.post {
                    if (done == null) { rec.close(); return@post }
                    try {
                        val s = SpeechService(rec, 16000.0f)
                        recognizer = rec; service = s
                        s.startListening(listener, timeoutMs.toInt())
                    } catch (e: Exception) {
                        SignalLog.dbg(ctx, "VOSK", "command listen failed: ${e.message}")
                        rec.close(); finish("")
                    }
                }
            } catch (e: Throwable) {
                SignalLog.dbg(ctx, "VOSK", "command start failed: ${e.message}")
                main.post { finish("") }
            }
        }.start()
    }

    private fun finish(text: String) {
        val cb = done ?: return
        done = null
        stop()
        cb(text)
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        try { service?.stop(); service?.shutdown() } catch (_: Exception) { }
        try { recognizer?.close() } catch (_: Exception) { }
        service = null; recognizer = null
    }

    private fun text(h: String?, key: String = "text"): String =
        try { JSONObject(h ?: "").optString(key).replace("[unk]", "").trim() } catch (_: Exception) { "" }

    private val listener = object : RecognitionListener {
        // A noisy room may never go quiet, and Vosk gives no final result on a timeout. So act on a command
        // once it has stayed the same for a moment, without waiting for silence.
        override fun onPartialResult(hypothesis: String?) {
            val t = text(hypothesis, "partial")
            if (t.isEmpty() || t == heardSoFar || done == null) return
            heardSoFar = t
            SignalLog.dbg(ctx, "VOSK", "command so far: '$t'")
            main.removeCallbacks(settle)
            if (Nav.parse(t) != null) main.postDelayed(settle, SETTLE_MS)
        }
        override fun onResult(hypothesis: String?) {
            val t = text(hypothesis)
            if (t.isNotEmpty()) main.post { finish(t) }
        }
        override fun onFinalResult(hypothesis: String?) {
            main.post { finish(text(hypothesis).ifEmpty { heardSoFar }) }
        }
        override fun onError(exception: Exception?) {
            SignalLog.dbg(ctx, "VOSK", "command error ${exception?.message}")
            main.post { finish("") }
        }
        override fun onTimeout() { main.post { finish(heardSoFar) } }
    }

    private companion object {
        const val SETTLE_MS = 900L
    }
}
