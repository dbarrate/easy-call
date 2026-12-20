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

    private val noise = setOf("[unk]", "uh", "um", "huh", "hmm", "oh")

    /**
     * The only things it can "hear". The real phrase is in here, along with lots of look-alikes and everyday words,
     * so a cough, a TV or a mumble lands on one of those instead of being forced into "hey ali".
     */
    private fun grammar(): String {
        val real = listOf("hey ali", "hi ali", "okay ali", "hello ali")
        val decoys = listOf(
            "hey", "hi", "okay", "ok", "hello", "ali", "all", "alley", "alice", "alex", "ellie", "eli", "ally", "allie", "elly", "lee", "hailey", "hey there",
            "hey you", "hey google", "hey siri", "hey alexa", "hey alex", "hey alice", "hey ellie", "hey eli", "hey elly", "hey lee", "hey all", "hey alley",
            "hi alex", "hi alice", "hi ellie", "okay alex", "okay google", "hello there", "hello all",
            "yes", "yeah", "no", "nope", "what", "why", "who", "when", "where", "how", "well", "so", "now", "right", "sure", "thanks", "thank you", "please",
            "sorry", "oh", "ah", "uh", "um", "huh", "hmm", "mm", "wow", "ha", "the", "and", "you", "i", "a", "it", "is", "to", "that", "this", "go", "come",
            "look", "see", "wait", "stop", "call", "home", "phone", "text", "turn it up", "turn it off", "i don't know", "come here", "hold on", "just a second",
            "good morning", "good night", "what time is it", "who is it", "[unk]"
        )
        return (real + decoys).joinToString(",", "[", "]") { "\"$it\"" }
    }

    private var lastLogged = 0L

    private var porcupine: PorcupineWake? = null

    fun start() {
        if (running) return
        running = true
        fired = false
        if (PorcupineWake.ready(ctx) && !porcupineFailed) {
            val p = PorcupineWake(ctx, onFail = { porcupineFailed = true; main.post { if (running) { running = false; start() } } }) {
                main.post { if (running && !fired) { fired = true; stop(); onWake() } }
            }
            porcupine = p
            p.start()
            return
        }
        Thread {
            try {
                val model = loadModel() ?: run { SignalLog.dbg(ctx, "VOSK", "no model, can't start"); running = false; return@Thread }
                SignalLog.dbg(ctx, "VOSK", "listening for Hey Ali")
                // Sound-alikes and noise words are in the list on purpose, so a grunt or a cough has somewhere else to land.
                val rec = Recognizer(model, 16000.0f, grammar())
                rec.setWords(true)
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
        porcupine?.stop(); porcupine = null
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

    /** Only a finished phrase counts, and only when every word is clearly heard and long enough to be real speech. */
    private fun check(json: String?, key: String) {
        if (!running || fired || json == null || key != "text") return
        val o = try { JSONObject(json) } catch (_: Exception) { return }
        val text = o.optString("text")
        if (!phrases.containsMatchIn(text)) {
            // Show what the sound turned into, so false beeps and misses can be explained. At most one line every few seconds.
            val now = System.currentTimeMillis()
            if (text.isNotBlank() && text != "[unk]" && now - lastLogged > 5000) { lastLogged = now; SignalLog.dbg(ctx, "VOSK", "heard something else: $text") }
            return
        }
        val words = o.optJSONArray("result")
        val all = (0 until (words?.length() ?: 0)).map { words!!.getJSONObject(it) }
        // Room noise comes through as extra "[unk]" words around the phrase. Judge only the real words.
        val real = all.filter { it.optString("word") !in noise }
        val span = if (real.size == 2) real[1].optDouble("end") - real[0].optDouble("start") else 0.0
        val ok = real.size == 2 && span <= 1.8 && real.all { it.optDouble("conf") >= 0.75 && it.optDouble("end") - it.optDouble("start") >= 0.12 }
        val detail = if (all.isEmpty()) text else all.joinToString(" ") {
            "${it.optString("word")}(${"%.2f".format(it.optDouble("conf"))},${"%.2f".format(it.optDouble("end") - it.optDouble("start"))}s)"
        }
        if (!ok) { SignalLog.dbg(ctx, "VOSK", "ignored (not clear enough): $detail"); return }
        fired = true
        SignalLog.dbg(ctx, "VOSK", "heard wake phrase: $detail")
        main.post { stop(); onWake() }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {}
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
        @Volatile private var porcupineFailed = false
        fun retryPorcupine() { porcupineFailed = false }
        fun available(ctx: Context) = VoskModel.ready(ctx)
        fun sharedModel(ctx: Context): Model? {
            cached?.let { return it }
            val d = VoskModel.dir(ctx) ?: return null
            return Model(d.absolutePath).also { cached = it }
        }
    }
}
