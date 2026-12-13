package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.SmsManager
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Text messages by voice. She says who, then whether it is a regular text or Messenger (if that person
 * has Messenger set up), then says the message. The app reads it back and she says "send" or taps Send.
 */
class TextActivity : Activity() {

    private enum class Method { SMS, MESSENGER }

    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private val handler = Handler(Looper.getMainLooper())
    private var talker: Talker? = null
    private var listener: OneShotListener? = null
    private var active = false
    private var heyAli: HeyAli? = null
    private var listening = false
    private var status = ""
    private var heard = ""
    private var error = ""
    private var tries = 0
    private var lastPrompt = 0L
    private var person: Pair<String, String>? = null
    private var choices: List<Pair<String, String>> = emptyList()
    private var method: Method? = null
    private var message = ""
    private var step = "who"   // who, method, message, confirm
    private var heardView: TextView? = null
    private var levelBar: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        listener = OneShotListener(this)
        heyAli = HeyAli(this, talker!!, Nav.Cmd.TEXT, "who to text, Phone, Social media, or Home") { said -> handleWho(listOf(said)) }.also {
            it.hint = { t, c -> status = t; if (!listening) render() }
        }
    }

    override fun onStart() {
        super.onStart()
        SignalLog.dbg(this, "SCREEN", "Text opened")
        active = true
        render()
        val who = intent.getStringExtra("who")
        intent.removeExtra("who")
        if (!who.isNullOrBlank() && hasMic()) {
            lastPrompt = System.currentTimeMillis()
            handleWho(listOf(who))
            return
        }
        if (!hasMic()) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11); return }
        // Quiet on open, like the Phone screen: she says "Hey Ali", or taps the microphone or a name.
        heyAli?.start()
    }

    override fun onStop() {
        active = false
        Quiet.set(this, false)
        stopAll()
        super.onStop()
    }

    override fun onDestroy() { talker?.shutdown(); super.onDestroy() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 11 && hasMic() && active) heyAli?.start()
        if (requestCode == 12 && checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) send()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun stopAll() {
        handler.removeCallbacksAndMessages(null)
        listening = false
        talker?.stop()
        listener?.cancelRetries()
        listener?.stop()
        heyAli?.stop()
    }

    private fun sayThen(text: String, block: () -> Unit) {
        var done = false
        val fallback = Runnable { if (!done) { done = true; block() } }
        handler.postDelayed(fallback, 9000)
        talker?.say(text) {
            handler.removeCallbacks(fallback)
            if (!done) { done = true; block() }
        }
    }

    // ------------------------------------------------------------ flow

    private fun startOver() {
        stopAll()
        person = null; choices = emptyList(); method = null; message = ""
        step = "who"; tries = 0; heard = ""; error = ""
        lastPrompt = System.currentTimeMillis()
        ask("Who do you want to text?", ::handleWho)
    }

    private fun ask(line: String, onHeard: (List<String>) -> Unit) {
        status = line
        render()
        sayThen(line) { listen(onHeard) }
    }

    private fun listen(onHeard: (List<String>) -> Unit) {
        if (!active) return
        val l = listener ?: return
        if (!l.available()) { error = "This phone has no voice recognition. Tap instead."; status = "Voice isn't available"; render(); return }
        listening = true
        heard = ""; error = ""
        status = "🎤 Get ready…"
        render()
        l.onReady = {
            if (active && listening) {
                status = "🎤 LISTENING… speak now"
                render()
            }
        }
        l.onPartial = { heard = it; heardView?.text = "I hear: $it" }
        handler.postDelayed({
            if (active) l.start { results, err ->
                listening = false
                if (results != null) onHeard(results) else { error = OneShotListener.errorWords(err); failed() }
            }
        }, 150)
    }

    private fun failed() {
        tries++
        if (!active) return
        if (tries >= 2) { status = "Tap a button below, or tap the microphone"; render(); heyAli?.start(); return }
        when (step) {
            "who" -> ask("Sorry, I didn't catch that. Who do you want to text?", ::handleWho)
            "method" -> ask("Sorry. Text message or Messenger?", ::handleMethod)
            "message" -> ask("Sorry. What do you want to say?", ::handleMessage)
            else -> ask("Sorry. Say send, say again, or cancel.", ::handleConfirm)
        }
    }

    private fun cancelled(heardList: List<String>) = NameMatch.saysCancel(heardList)

    private fun handleWho(h: List<String>) {
        if (cancelled(h)) { status = "Okay"; render(); heyAli?.start(); return }
        val found = NameMatch.find(h, Prefs.favorites(this))
        val spoken = methodFrom(h)
        when {
            found.size == 1 -> choose(found[0], spoken)
            found.size > 1 -> { choices = found; status = "Which one? Tap a name."; render(); heyAli?.start() }
            else -> { error = "I didn't know that name."; failed() }
        }
    }

    private fun methodFrom(h: List<String>): Method? {
        val t = h.joinToString(" ").lowercase()
        return when {
            "messenger" in t || "facebook" in t || "fb" in t.split(" ") -> Method.MESSENGER
            "text" in t || "sms" in t || "regular" in t || "normal" in t || "message" in t -> Method.SMS
            else -> null
        }
    }

    private fun choose(p: Pair<String, String>, spoken: Method?) {
        person = p; choices = emptyList(); tries = 0
        val hasMessenger = Prefs.messengerId(this, p.second).isNotBlank()
        if (Prefs.isFb(p.second)) {
            if (hasMessenger) pick(Method.MESSENGER) else { status = "${p.first} has no Messenger name yet. Add it in Settings."; render(); heyAli?.start() }
            return
        }
        when {
            spoken == Method.MESSENGER && hasMessenger -> pick(Method.MESSENGER)
            spoken == Method.SMS || !hasMessenger -> pick(Method.SMS)
            else -> { step = "method"; ask("Text message or Messenger?", ::handleMethod) }
        }
    }

    private fun handleMethod(h: List<String>) {
        if (cancelled(h)) { status = "Okay"; person = null; render(); heyAli?.start(); return }
        val m = methodFrom(h)
        if (m == null) { error = "I didn't catch which."; failed() } else pick(m)
    }

    private fun pick(m: Method) {
        method = m; tries = 0; step = "message"
        ask("What do you want to say to ${person?.first}?", ::handleMessage)
    }

    private fun handleMessage(h: List<String>) {
        if (cancelled(h)) { status = "Okay"; person = null; method = null; render(); heyAli?.start(); return }
        message = h[0].trim().replaceFirstChar { it.uppercase() }
        tries = 0; step = "confirm"
        val how = if (method == Method.MESSENGER) "on Messenger" else "by text message"
        ask("To ${person?.first} $how: $message. Say send, or say again.", ::handleConfirm)
    }

    private fun handleConfirm(h: List<String>) {
        val t = h.joinToString(" ").lowercase()
        when {
            cancelled(h) || "cancel" in t || "stop" in t || "no" in t.split(" ") -> { status = "Okay, not sent"; person = null; method = null; message = ""; render(); heyAli?.start() }
            "again" in t || "redo" in t || "change" in t || "repeat" in t -> pick(method ?: Method.SMS)
            "send" in t || "yes" in t || "okay" in t || "ok" in t.split(" ") || "go" in t.split(" ") -> send()
            else -> { error = "I didn't catch that."; failed() }
        }
    }

    private fun send() {
        val p = person ?: return
        stopAll()
        if (method == Method.MESSENGER) {
            status = "Sending on Messenger…"
            render()
            if (!MessengerLauncher.start(this, Prefs.messengerId(this, p.second), false, null, message)) {
                status = "Couldn't open Messenger"; render(); heyAli?.start()
            } else {
                Toast.makeText(this, "Opening Messenger to send", Toast.LENGTH_LONG).show()
                person = null; method = null; message = ""; step = "who"
            }
            return
        }
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 12)
            return
        }
        try {
            val sms = getSystemService(SmsManager::class.java)
            val number = p.second.filter { it.isDigit() || it == '+' }
            sms.sendMultipartTextMessage(number, null, sms.divideMessage(message), null, null)
            status = "✅ Sent to ${p.first}"
            talker?.say("Message sent.") { }
        } catch (e: Exception) {
            status = "Couldn't send the text"
            error = e.javaClass.simpleName
        }
        person = null; method = null; message = ""; step = "who"
        render()
        heyAli?.start()
    }

    // ------------------------------------------------------------ screen

    private fun render() {
        content.removeAllViews()
        heardView = null; levelBar = null
        scroll.setBackgroundColor(if (listening) Colors.bgListening else Colors.bg)
        content.addView(label("Text message", 32f, Colors.pink, bold = true))
        if (status.isNotEmpty()) {
            content.addView(label(status, 26f, if (listening) Colors.red else Colors.blue, bold = true).apply { setPadding(0, dp(14), 0, dp(8)) })
        }
        if (listening) {
            heardView = label(if (heard.isEmpty()) "I hear: …" else "I hear: $heard", 22f, Colors.ink)
            content.addView(heardView)
        } else if (error.isNotEmpty()) {
            content.addView(label(error, 20f, Color.parseColor("#FFB366"), bold = true))
        }
        person?.let { p ->
            val how = when (method) { Method.MESSENGER -> " · Messenger"; Method.SMS -> " · text message"; else -> "" }
            content.addView(label(p.first + how, 26f, Colors.ink, bold = true).apply { setPadding(0, dp(8), 0, dp(4)) })
        }
        if (message.isNotEmpty() && step == "confirm") {
            content.addView(label("“$message”", 24f, Colors.ink).apply { setPadding(0, dp(4), 0, dp(12)) })
        }

        content.addView(bigButton(
            if (listening) "🎤  LISTENING… (tap to restart)" else "🎤  Tap, then say who to text",
            if (listening) Colors.red else Colors.green, 24f, 110
        ).apply { setOnClickListener { startOver() } })

        val p = person
        when {
            p != null && step == "method" -> {
                content.addView(bigButton("💬  Text message", Colors.green, 26f, 96).apply { setOnClickListener { stopAll(); pick(Method.SMS) } })
                content.addView(softButton("💜  Messenger", 26f, 96).apply { setOnClickListener { stopAll(); pick(Method.MESSENGER) } })
            }
            p != null && step == "confirm" -> {
                content.addView(bigButton("✅  Send", Colors.green, 30f, 110).apply { setOnClickListener { stopAll(); send() } })
                content.addView(softButton("🎤  Say it again", 22f, 80).apply { setOnClickListener { stopAll(); pick(method ?: Method.SMS) } })
            }
            p != null -> { }
            else -> {
                val list = if (choices.isNotEmpty()) choices else Prefs.favorites(this)
                list.forEach { person0 ->
                    content.addView(bigButton(person0.first, Colors.green, 28f, 90).apply {
                        setOnClickListener { stopAll(); choose(person0, null) }
                    })
                }
                if (list.isEmpty()) content.addView(label("No people yet. Open Setup to add them.", 20f, Colors.grey))
            }
        }
        content.addView(softButton(if (p != null) "Cancel" else "←  Back", 20f, 64).apply {
            setOnClickListener {
                if (p != null) { stopAll(); person = null; method = null; message = ""; step = "who"; status = ""; render(); heyAli?.start() } else finish()
            }
        })
    }
}
