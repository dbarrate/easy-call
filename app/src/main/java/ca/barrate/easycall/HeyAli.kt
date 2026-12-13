package ca.barrate.easycall

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper

/**
 * "Hey Ali" for any screen: waits for the wake phrase, says "Yes?", listens for one command, and does it.
 * [screen] is the command that means "this screen". If she says it, [onPerson] gets her words (a name, for Phone and Text).
 */
class HeyAli(
    private val act: Activity,
    private val talker: Talker,
    private val screen: Nav.Cmd?,
    private val prompt: String,
    private val onPerson: ((String) -> Unit)? = null,
) {
    private var line: android.widget.TextView? = null
    private var lineText = "🎤 Say “Hey Ali”, then $prompt"
    private var lineColor = Colors.green

    private fun show(t: String, c: Int) {
        lineText = t; lineColor = c
        line?.let { it.text = t; it.setTextColor(c) }
    }

    /** The same "Say Hey Ali" line on every page. Call it each time the screen is rebuilt, and put the result under the title. */
    fun makeLine(): android.widget.TextView {
        val v = act.label(lineText, 18f, lineColor).apply {
            setPadding(act.dp(8), act.dp(2), act.dp(8), act.dp(10))
        }
        line = v
        return v
    }
    private val handler = Handler(Looper.getMainLooper())
    private var vosk: VoskWake? = null
    private var wake: WakeListener? = null
    private val oneShot = OneShotListener(act)
    private var on = false

    fun start() {
        if (on) return
        if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        on = true
        handler.postDelayed({ begin() }, 200)
    }

    fun stop() {
        on = false
        handler.removeCallbacksAndMessages(null)
        vosk?.stop(); wake?.stop()
        oneShot.cancelRetries(); oneShot.stop()
        Quiet.set(act, false)
    }

    private fun begin() {
        if (!on || ExtCalls.current != null) return
        if (VoskWake.available(act)) {
            val v = vosk ?: VoskWake(act) { handler.post { woke("") } }.also { vosk = it }
            show("🎤 Say “Hey Ali”, then $prompt", Colors.green)
            v.start()
            return
        }
        val w = wake ?: WakeListener(act) { rest -> handler.post { woke(rest) } }.also { wake = it }
        if (!w.available()) return
        show("🎤 Say “Hey Ali”, then $prompt", Colors.green)
        Quiet.set(act, true)
        w.start()
    }

    private fun woke(rest: String) {
        if (!on) return
        SignalLog.dbg(act, "HEYALI", "${act.javaClass.simpleName}: woke, rest='$rest'")
        vosk?.stop(); wake?.stop()
        Quiet.set(act, false)
        if (Nav.parse(rest) != null) { said(rest); return }
        show("Yes? I'm listening…", Colors.pink)
        Ding.play()
        oneShot.onReady = { show("🎤 LISTENING… say what you want", Colors.red) }
        handler.postDelayed({
            if (on) oneShot.start { results, _ -> said(results?.firstOrNull() ?: "") }
        }, Ding.WAIT_MS)
    }

    private fun said(s: String) {
        if (!on) return
        val cmd = Nav.parse(s)
        SignalLog.dbg(act, "HEYALI", "${act.javaClass.simpleName}: heard '$s' -> $cmd")
        when {
            cmd == null -> sorry()
            cmd == screen -> {
                val p = onPerson
                if (p != null) { stop(); p(s) } else { on = true; handler.postDelayed({ begin() }, 300) }
            }
            else -> { stop(); Nav.execute(act, cmd, s) }
        }
    }

    private fun sorry() {
        show("Sorry, I didn't get that", Colors.red)
        talker.say("Sorry. Say $prompt.") {
            if (on) handler.postDelayed({ begin() }, 500)
        }
    }
}
