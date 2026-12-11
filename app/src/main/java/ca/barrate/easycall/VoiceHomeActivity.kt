package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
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
    private var talker: Talker? = null
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var lastPrompt = 0L
    private var tries = 0
    private var status = ""
    private var person: Pair<String, String>? = null
    private var choices: List<Pair<String, String>> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.WHITE) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
    }

    override fun onStart() {
        super.onStart()
        active = true
        render()
        if (!hasMic()) {
            if (Prefs.voiceAuto(this)) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 9)
            return
        }
        if (Prefs.voiceAuto(this) && System.currentTimeMillis() - lastPrompt > 20_000 && Prefs.favorites(this).isNotEmpty()) {
            askWho()
        }
    }

    override fun onStop() {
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
        if (hasMic() && active) askWho()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun stopAll() {
        talker?.stop()
        recognizer?.destroy()
        recognizer = null
    }

    // ------------------------------------------------------------ the conversation

    private fun askWho() {
        stopAll()
        person = null
        choices = emptyList()
        tries = 0
        lastPrompt = System.currentTimeMillis()
        promptWho("Who do you want to call?")
    }

    private fun promptWho(line: String) {
        status = line
        render()
        talker?.say(line) { listen(::handleWho, ::whoFailed) }
    }

    private fun whoFailed() {
        tries++
        if (!active) return
        if (tries >= 2) {
            status = "Tap a name, or tap the microphone"
            render()
        } else {
            promptWho("Sorry, I didn't catch that. Who do you want to call?")
        }
    }

    private fun handleWho(heard: List<String>) {
        if (NameMatch.saysCancel(heard)) { status = "Okay"; render(); return }
        val people = Prefs.favorites(this)
        val found = NameMatch.find(heard, people)
        when {
            found.isEmpty() -> whoFailed()
            found.size > 1 -> {
                choices = found
                status = "I found " + found.joinToString(" and ") { it.first } + ". Tap one."
                render()
                talker?.say(status) { }
            }
            else -> choose(found[0], NameMatch.method(heard))
        }
    }

    private fun choose(p: Pair<String, String>, spoken: NameMatch.Method?) {
        person = p
        choices = emptyList()
        val hasMessenger = Prefs.messengerId(this, p.second).isNotBlank()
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
        talker?.say(status) { listen(::handleMethod, ::methodFailed) }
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
            talker?.say(status) { listen(::handleMethod, ::methodFailed) }
        }
    }

    private fun handleMethod(heard: List<String>) {
        if (NameMatch.saysCancel(heard)) { person = null; status = "Okay"; render(); return }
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
        talker?.say(how) { start(p, m) }
    }

    private fun start(p: Pair<String, String>, m: NameMatch.Method) {
        when (m) {
            NameMatch.Method.PHONE -> placePhoneCall(p.second)
            else -> {
                val id = Prefs.messengerId(this, p.second)
                if (!MessengerLauncher.start(this, id, m == NameMatch.Method.VIDEO)) {
                    Toast.makeText(this, "Couldn't open Messenger", Toast.LENGTH_LONG).show()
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

    private fun listen(onResult: (List<String>) -> Unit, onFail: () -> Unit) {
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status = "Voice isn't available. Tap a name."; render(); return }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        var delivered = false
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (delivered || !active) return
                delivered = true
                val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
                if (l.isEmpty()) onFail() else onResult(l)
            }
            override fun onError(error: Int) {
                if (delivered || !active) return
                delivered = true
                onFail()
            }
            override fun onReadyForSpeech(params: Bundle?) { status = "Listening…"; render() }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        )
    }

    // ------------------------------------------------------------ screen

    private fun render() {
        content.removeAllViews()
        content.addView(label("Ali's App", 30f, Color.BLACK, bold = true))
        if (status.isNotEmpty()) {
            content.addView(label(status, 28f, Colors.blue, bold = true).apply { setPadding(0, dp(16), 0, dp(8)) })
        }
        content.addView(bigButton("🎤  Tap, then say who to call", Colors.green, 26f, 130).apply {
            setOnClickListener { askWho() }
        })

        val p = person
        val people = Prefs.favorites(this)
        if (p != null) {
            content.addView(label(p.first, 34f, Color.BLACK, bold = true).apply { setPadding(0, dp(12), 0, dp(4)) })
            content.addView(bigButton("📞  Phone", Colors.green, 28f, 100).apply {
                setOnClickListener { go(p, NameMatch.Method.PHONE) }
            })
            if (Prefs.messengerId(this, p.second).isNotBlank()) {
                content.addView(bigButton("💬  Messenger", Colors.blue, 28f, 100).apply {
                    setOnClickListener { go(p, NameMatch.Method.MESSENGER) }
                })
                content.addView(bigButton("🎥  Video Messenger", Colors.blue, 28f, 100).apply {
                    setOnClickListener { go(p, NameMatch.Method.VIDEO) }
                })
            }
            content.addView(bigButton("Cancel", Colors.grey, 22f, 64).apply {
                setOnClickListener { stopAll(); person = null; status = ""; render() }
            })
        } else {
            val list = if (choices.isNotEmpty()) choices else people
            list.forEach { person0 ->
                content.addView(bigButton(person0.first, Colors.green, 30f, 100).apply {
                    setOnClickListener { stopAll(); choose(person0, null) }
                })
            }
            if (people.isEmpty()) {
                content.addView(label("No people yet. Open Setup to add them.", 22f, Colors.grey).apply {
                    setPadding(0, dp(16), 0, 0)
                })
            }
        }

        content.addView(bigButton("📋  Recent calls", Colors.grey, 20f, 64).apply {
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
                    startActivity(Intent(this@VoiceHomeActivity, HistoryActivity::class.java))
                } else {
                    startActivity(Intent(this@VoiceHomeActivity, MainActivity::class.java))
                }
            }
        })
        content.addView(bigButton("⚙  Setup", Colors.grey, 20f, 64).apply {
            setOnClickListener { stopAll(); startActivity(Intent(this@VoiceHomeActivity, MainActivity::class.java)) }
        })
    }
}
