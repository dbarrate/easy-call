package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.telecom.TelecomManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/**
 * Her front screen. She says who to call ("call Daniel"), the app asks how
 * (Phone, Messenger or Video Messenger) and makes the call. Everything is also a big button.
 */
class VoiceHomeActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private val handler = Handler(Looper.getMainLooper())
    private var listening = false
    private var errorText = ""
    private var heardView: TextView? = null
    private var levelBar: View? = null
    private var heardText = ""
    private var talker: Talker? = null
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var heyAli: HeyAli? = null
    private var quietRounds = 0
    private var lastPrompt = 0L
    private var tries = 0
    private var status = ""
    private var person: Pair<String, String>? = null
    private var choices: List<Pair<String, String>> = emptyList()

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
        heyAli = HeyAli(this, talker!!, Nav.Cmd.PHONE, "who to call, Home, Text messages, or Social media") { said -> handleWho(listOf(said)) }.also {
        }
        SignalWatcher.start(this)
    }

    private val ticker = Handler(Looper.getMainLooper())
    private var lastSig: Boolean? = null
    private val tick = object : Runnable {
        override fun run() {
            val now = SignalWatcher.signalOk(this@VoiceHomeActivity)
            if (now != lastSig && !listening && person == null) render()
            ticker.postDelayed(this, 5000)
        }
    }

    override fun onStart() {
        super.onStart()
        SignalLog.dbg(this, "SCREEN", "Phone opened")
        active = true
        render()
        ticker.removeCallbacks(tick)
        ticker.postDelayed(tick, 5000)
        val who = intent.getStringExtra("who")
        intent.removeExtra("who")
        if (!who.isNullOrBlank()) {
            lastPrompt = System.currentTimeMillis()
            handleWho(listOf(who))
            return
        }
        val fresh = Missed.unspoken(this)
        if (fresh.isNotEmpty()) {
            Missed.markSpoken(this)
            lastPrompt = System.currentTimeMillis()
            val who = fresh.map { it.name }.distinct().joinToString(" and ")
            sayThen("You missed a call from $who.") { if (active) heyAli?.start() }
            return
        }
        if (!hasMic()) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 9)
            return
        }
        // No spoken question when the screen opens: she says "Hey Ali", or taps a name or the microphone.
        heyAli?.start()
    }

    override fun onStop() {
        ticker.removeCallbacks(tick)
        active = false
        stopAll()
        super.onStop()
    }

    override fun onDestroy() {
        talker?.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (hasMic() && active) heyAli?.start()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun stopAll() {
        handler.removeCallbacksAndMessages(null)
        listening = false
        talker?.stop()
        recognizer?.destroy()
        recognizer = null
        heyAli?.stop()
        Quiet.set(this, false)
    }

    /** Speaks a line, then runs block. Runs it anyway after 7 seconds in case speech never finishes. */
    private fun sayThen(text: String, block: () -> Unit) {
        var done = false
        val fallback = Runnable { if (!done) { done = true; block() } }
        handler.postDelayed(fallback, 7000)
        talker?.say(text) {
            handler.removeCallbacks(fallback)
            if (!done) { done = true; block() }
        }
    }

    // ------------------------------------------------------------ the conversation

    private fun askWho() {
        stopAll()
        person = null
        choices = emptyList()
        tries = 0
        errorText = ""
        heardText = ""
        lastPrompt = System.currentTimeMillis()
        serverRetries = 0
        quietRounds = 0
        promptWho("Who do you want to call?")
    }

    private fun promptWho(line: String) {
        status = line
        render()
        sayThen(line) { quietRounds = 0; listen(::handleWho, ::whoFailed) }
    }

    private fun whoFailed() {
        tries++
        if (!active) return
        if (tries >= 2) {
            status = "Tap a name, or tap the microphone"
            render()
            heyAli?.start()
        } else {
            promptWho("Sorry, I didn't catch that. Who do you want to call?")
        }
    }

    private fun handleWho(heard: List<String>) {
        if (NameMatch.saysCancel(heard)) { status = "Okay"; render(); heyAli?.start(); return }
        val people = Prefs.favorites(this)
        val found = NameMatch.find(heard, people)
        when {
            found.isEmpty() -> whoFailed()
            found.size > 1 -> {
                choices = found
                status = "I found " + found.joinToString(" and ") { it.first } + ". Tap one."
                render()
                heyAli?.start()
                talker?.say(status) { }
            }
            else -> choose(found[0], NameMatch.method(heard))
        }
    }

    private fun choose(p: Pair<String, String>, spoken: NameMatch.Method?) {
        person = p
        choices = emptyList()
        val hasMessenger = Prefs.messengerId(this, p.second).isNotBlank()
        if (Prefs.isFb(p.second)) {
            // Only on Facebook: there is no phone number, so it is always Messenger.
            if (hasMessenger) go(p, if (spoken == NameMatch.Method.VIDEO) NameMatch.Method.VIDEO else NameMatch.Method.MESSENGER)
            else { status = "${p.first} has no Messenger name yet. Add it in Settings."; render(); heyAli?.start() }
            return
        }
        when {
            spoken != null && (spoken == NameMatch.Method.PHONE || hasMessenger) -> go(p, spoken)
            !hasMessenger -> go(p, NameMatch.Method.PHONE)
            else -> askMethod(p)
        }
    }

    private fun askMethod(p: Pair<String, String>) {
        tries = 0
        status = "Phone, Messenger, or Video Messenger?"
        render()
        sayThen(status) { quietRounds = 0; listen(::handleMethod, ::methodFailed) }
    }

    private fun methodFailed() {
        tries++
        val p = person ?: return
        if (!active) return
        if (tries >= 2) {
            status = "Tap Phone, Messenger or Video Messenger"
            render()
        } else {
            status = "Sorry. Phone, Messenger, or Video Messenger?"
            render()
            sayThen(status) { quietRounds = 0; listen(::handleMethod, ::methodFailed) }
        }
    }

    private fun handleMethod(heard: List<String>) {
        if (NameMatch.saysCancel(heard)) { person = null; status = "Okay"; render(); heyAli?.start(); return }
        val m = NameMatch.method(heard)
        val p = person ?: return
        if (m == null) methodFailed() else go(p, m)
    }

    private fun go(p: Pair<String, String>, m: NameMatch.Method) {
        stopAll()
        val how = when (m) {
            NameMatch.Method.PHONE -> "Calling ${p.first}"
            NameMatch.Method.MESSENGER -> "Calling ${p.first} on Messenger"
            NameMatch.Method.VIDEO -> "Video calling ${p.first} on Messenger"
        }
        status = how
        render()
        sayThen(how) { start(p, m) }
    }

    private fun start(p: Pair<String, String>, m: NameMatch.Method) {
        when (m) {
            NameMatch.Method.PHONE -> placePhoneCall(p.second)
            else -> {
                val id = Prefs.messengerId(this, p.second)
                val on = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
                if (!on.contains(packageName)) {
                    Toast.makeText(this, "Opening the chat. To start the call by itself, turn on Ali's App in Accessibility (Setup).", Toast.LENGTH_LONG).show()
                }
                val backup = p.second.takeUnless { Prefs.isFb(it) }
                if (!MessengerLauncher.start(this, id, m == NameMatch.Method.VIDEO, backup)) {
                    MessengerLauncher.fallbackCall(this, backup)
                }
            }
        }
        person = null
    }

    private fun placePhoneCall(number: String) {
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Open Setup and allow phone permission", Toast.LENGTH_LONG).show()
            return
        }
        try {
            getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), Bundle())
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't place the call", Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------ listening

    private var serverRetries = 0

    private fun errorWords(e: Int) = when (e) {
        11 -> "The voice service kept disconnecting. Restart the phone, or update the Google app."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "No internet for voice. Check Wi-Fi or data."
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't hear anything."
        SpeechRecognizer.ERROR_AUDIO -> "Microphone problem."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone is not allowed."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice is busy. Try again."
        SpeechRecognizer.ERROR_SERVER -> "Voice service problem."
        else -> "Voice error $e."
    }

    private fun beep() {
        try {
            val t = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            t.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            handler.postDelayed({ t.release() }, 500)
        } catch (_: Exception) { }
    }

    private fun listen(onResult: (List<String>) -> Unit, onFail: () -> Unit) {
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            errorText = "This phone has no voice recognition (Google app missing or turned off). Tap a name."
            status = "Voice isn't available"
            render()
            return
        }
        recognizer?.destroy()
        Quiet.set(this, true)
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        var delivered = false
        var gotSpeech = false
        val settle = Runnable { if (!delivered) try { r.stopListening() } catch (_: Exception) { } }
        errorText = ""
        heardText = ""
        listening = true
        status = "🎤 Get ready…"
        render()
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (delivered || !active) return
                delivered = true
                handler.removeCallbacks(settle)
                Quiet.set(this@VoiceHomeActivity, false)
                listening = false
                val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
                heardText = l.firstOrNull() ?: ""
                if (l.isEmpty()) { errorText = "Didn't hear anything."; onFail() } else onResult(l)
            }
            override fun onError(error: Int) {
                if (delivered || !active) return
                delivered = true
                handler.removeCallbacks(settle)
                SignalLog.dbg(this@VoiceHomeActivity, "VOICE", "Phone screen error $error (gotSpeech=$gotSpeech quietRounds=$quietRounds)")
                // Heard nothing: listen again, up to three rounds in total.
                if ((error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH) && !gotSpeech && quietRounds < 2) {
                    quietRounds++
                    handler.postDelayed({ if (active) listen(onResult, onFail) }, 150)
                    return
                }
                Quiet.set(this@VoiceHomeActivity, false)
                // 11 = the phone's speech service disconnected. Wait a moment and try again.
                if (error == 11 && serverRetries < 3) {
                    serverRetries++
                    errorText = "Voice reconnecting…"
                    render()
                    handler.postDelayed({ if (active) listen(onResult, onFail) }, 1000)
                    return
                }
                listening = false
                errorText = errorWords(error)
                onFail()
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onPartialResults(partialResults: Bundle?) {
                val l = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!l.isNullOrEmpty()) {
                    heardText = l[0]; heardView?.text = "I hear: " + l[0]
                    if (l[0].isNotBlank()) { gotSpeech = true; handler.removeCallbacks(settle); handler.postDelayed(settle, 1400) }
                }
            }
            override fun onReadyForSpeech(params: Bundle?) {
                if (!active || delivered) return
                status = "🎤 LISTENING… speak now"
                render()
            }
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        // Short pause so the beep isn't picked up as speech.
        handler.postDelayed({
            if (active && recognizer === r) {
                try {
                    r.startListening(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L)
                            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4500L)
                            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 5000L)
                    )
                } catch (e: Exception) {
                    listening = false
                    errorText = "Couldn't start voice: ${e.javaClass.simpleName}"
                    render()
                }
            }
        }, 150)
    }

    // ------------------------------------------------------------ screen

    private fun render() {
        content.removeAllViews()
        heardView = null
        levelBar = null
        scroll.setBackgroundColor(if (listening) Colors.bgListening else Colors.bg)
        content.addView(label("Ali's App", 32f, Colors.pink, bold = true))
        content.addView(versionLabel())
        heyAli?.let { content.addView(it.makeLine()) }
        lastSig = SignalWatcher.signalOk(this)
        if (lastSig == false) {
            content.addView(label("⚠️ NO PHONE SIGNAL\nCalls can't come in right now", 26f, Colors.red, bold = true).apply {
                setPadding(0, dp(8), 0, dp(12))
            })
        }
        val missed = Missed.list(this)
        if (missed.isNotEmpty() && person == null) {
            val fmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
            missed.take(3).forEach { m ->
                content.addView(label("📵 Missed call: ${m.name} (${fmt.format(java.util.Date(m.time))})", 24f, Colors.red, bold = true).apply {
                    setPadding(0, dp(8), 0, dp(4))
                })
                if (m.number.isNotBlank()) {
                    content.addView(bigButton("Call back ${m.name}", Colors.green, 26f, 100).apply {
                        setOnClickListener { confirmCall("Call back ${m.name}?") { Missed.remove(this@VoiceHomeActivity, m.number); stopAll(); placePhoneCall(m.number); render() } }
                    })
                }
            }
            content.addView(softButton("Dismiss missed calls", 18f, 56).apply {
                setOnClickListener { Missed.clear(this@VoiceHomeActivity); render() }
            })
        }
        if (status.isNotEmpty()) {
            content.addView(label(status, 28f, if (listening) Colors.red else Colors.blue, bold = true).apply {
                setPadding(0, dp(16), 0, dp(8))
            })
        }
        if (listening) {
            heardView = label(if (heardText.isEmpty()) "I hear: …" else "I hear: $heardText", 22f, Colors.ink)
            content.addView(heardView)
        } else {
            if (heardText.isNotEmpty()) content.addView(label("I heard: $heardText", 20f, Colors.grey))
            if (errorText.isNotEmpty()) content.addView(label(errorText, 20f, Color.parseColor("#FFB366"), bold = true))
        }
        if (!listening) content.addView(bigButton("🎤  Tap, then say who to call", Colors.green, 26f, 130)
            .apply { setOnClickListener { askWho() } })

        val help = Prefs.help(this)
        if (help != null && person == null) {
            content.addView(bigButton("🆘  Call ${help.first} for help", Colors.red, 26f, 110).apply {
                setOnClickListener { confirmCall("Call ${help.first} for help?") { stopAll(); placePhoneCall(help.second) } }
            })
        }

        val p = person
        val people = Prefs.favorites(this)
        if (p != null) {
            content.addView(label(p.first, 34f, Colors.ink, bold = true).apply { setPadding(0, dp(12), 0, dp(4)) })
            content.addView(bigButton("📞  Phone", Colors.green, 28f, 100).apply {
                setOnClickListener { confirmCall("Call ${p.first}?") { go(p, NameMatch.Method.PHONE) } }
            })
            if (Prefs.messengerId(this, p.second).isNotBlank()) {
                content.addView(softButton("💬  Messenger", 28f, 100).apply {
                    setOnClickListener { confirmCall("Call ${p.first} on Messenger?") { go(p, NameMatch.Method.MESSENGER) } }
                })
                content.addView(softButton("🎥  Video Messenger", 28f, 100).apply {
                    setOnClickListener { confirmCall("Video call ${p.first} on Messenger?") { go(p, NameMatch.Method.VIDEO) } }
                })
            }
            content.addView(softButton("Cancel", 22f, 64).apply {
                setOnClickListener { stopAll(); person = null; status = ""; render(); heyAli?.start() }
            })
        } else {
            val list = if (choices.isNotEmpty()) choices else people
            list.forEach { person0 ->
                content.addView(bigButton(person0.first, Colors.green, 30f, 100).apply {
                    setOnClickListener {
                        if (Prefs.messengerId(this@VoiceHomeActivity, person0.second).isBlank() && !Prefs.isFb(person0.second))
                            confirmCall("Call ${person0.first}?") { stopAll(); choose(person0, null) }
                        else { stopAll(); choose(person0, null) }
                    }
                })
            }
            if (people.isEmpty()) {
                content.addView(label("No people yet. Open Setup to add them.", 22f, Colors.grey).apply {
                    setPadding(0, dp(16), 0, 0)
                })
            }
        }

        content.addView(softButton("📋  Recent calls", 20f, 64).apply {
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
                    startActivity(Intent(this@VoiceHomeActivity, HistoryActivity::class.java))
                } else {
                    startActivity(Intent(this@VoiceHomeActivity, MainActivity::class.java))
                }
            }
        })
        content.addView(softButton("⚙  Setup", 20f, 64).apply {
            setOnClickListener { stopAll(); startActivity(Intent(this@VoiceHomeActivity, MainActivity::class.java)) }
        })
    }
}
