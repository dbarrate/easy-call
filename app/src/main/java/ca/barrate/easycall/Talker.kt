package ca.barrate.easycall

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Speaks a line out loud, then runs `then` when it has finished.
 * Once the offline "Hey Ali" voice is installed the questions are silent (the screen shows them instead),
 * unless [always] is set, which alarms and warnings use.
 */
class Talker(private val ctx: Context, private val always: Boolean = false) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ok = false
    private var initDone = false
    private val queue = mutableListOf<() -> Unit>()
    private val after = HashMap<String, () -> Unit>()

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ok = status == TextToSpeech.SUCCESS
            if (ok) { tts?.language = Locale.getDefault(); tts?.setSpeechRate(Prefs.speechRate(ctx)) }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { main.post { after.remove(utteranceId)?.invoke() } }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { main.post { after.remove(utteranceId)?.invoke() } }
            })
            main.post {
                initDone = true
                queue.toList().forEach { it() }
                queue.clear()
            }
        }
    }

    private fun silent() = !always && VoskWake.available(ctx) && Prefs.wake(ctx)

    fun say(text: String, then: () -> Unit) {
        if (silent()) { main.post { then() }; return }
        if (!initDone) { queue.add { say(text, then) }; return }
        val t = tts
        if (!ok || t == null) { then(); return }
        val id = UUID.randomUUID().toString()
        after[id] = then
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stop() {
        after.clear()
        queue.clear()
        tts?.stop()
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
