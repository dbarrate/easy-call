package ca.barrate.easycall

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Her main screen: Phone, Text messages, Social media. */
class HomeActivity : Activity() {

    private lateinit var content: LinearLayout
    private var talker: Talker? = null
    private val handler = Handler(Looper.getMainLooper())
    private var shown = ""
    private var wake: WakeListener? = null
    private var vosk: VoskWake? = null
    private var oneShot: OneShotListener? = null
    private var hintView: TextView? = null
    private var active = false
    private var busy = false

    private val tick = object : Runnable {
        override fun run() { if (stateKey() != shown) render(); handler.postDelayed(this, 5000) }
    }

    private fun stateKey() =
        SignalWatcher.signalOk(this).toString() + "|" + clock() + "|" + Missed.list(this).size

    private fun clock() = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        oneShot = OneShotListener(this)
        SignalWatcher.start(this)
    }

    private fun hasMic() = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 21 && active) startWake()
    }

    private fun hint(text: String, color: Int = Colors.grey) { hintView?.text = text; hintView?.setTextColor(color) }

    private fun startWake() {
        if (!active || busy || !Prefs.wake(this)) { hint("Tap a button, or tap the microphone"); return }
        if (!hasMic()) { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 21); return }
        if (VoskWake.available(this)) {
            val v = vosk ?: VoskWake(this) { handler.post { heardWake("") } }.also { vosk = it }
            hint("🎤 Say “Hey Ali”, then Phone, Text messages, or Social media", Colors.green)
            v.start()
            return
        }
        val w = wake ?: WakeListener(this) { rest -> handler.post { heardWake(rest) } }.also { wake = it }
        if (!w.available()) { hint("Voice isn't available on this phone"); return }
        hint("🎤 Say “Hey Ali”, then Phone, Text messages, or Social media\n(Setup has a better “Hey Ali” voice to download)", Colors.green)
        setQuiet(true)
        w.start()
    }

    private var quiet = false

    /** Silences the phone's own "listening" chimes while we only wait for "Hey Ali". */
    private fun setQuiet(on: Boolean) {
        if (quiet == on) return
        quiet = on
        val am = getSystemService(android.media.AudioManager::class.java)
        val streams = listOf(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.STREAM_NOTIFICATION, android.media.AudioManager.STREAM_SYSTEM)
        for (st in streams) {
            try { am.adjustStreamVolume(st, if (on) android.media.AudioManager.ADJUST_MUTE else android.media.AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) { }
        }
    }

    private fun stopWake() { setQuiet(false); vosk?.stop(); wake?.stop(); oneShot?.cancelRetries(); oneShot?.stop() }

    private fun ding() { try { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80).startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 200) } catch (_: Exception) { } }

    private fun heardWake(rest: String) {
        if (!active) return
        busy = true
        setQuiet(false)
        ding()
        if (parse(rest) != null) { execute(rest); return }
        hint("Yes? I'm listening…", Colors.pink)
        talker?.say("Yes?") {
            if (!active) return@say
            val l = oneShot ?: return@say
            l.onReady = { hint("🎤 LISTENING… say what you want", Colors.red) }
            handler.postDelayed({
                if (active) l.start { results, _ ->
                    val said = results?.firstOrNull() ?: ""
                    if (parse(said) != null) execute(said) else { retry(said) }
                }
            }, 150)
        }
    }

    private fun retry(said: String) {
        hint("Sorry, I didn't get that", Colors.red)
        talker?.say("Sorry. Say phone, text messages, or social media.") {
            busy = false
            handler.postDelayed({ startWake() }, 500)
        }
    }

    private enum class Cmd { PHONE, TEXT, SOCIAL, FACEBOOK, INSTAGRAM, EMAIL }

    private fun parse(s: String): Cmd? {
        val t = s.lowercase()
        return when {
            "facebook" in t && "messenger" !in t -> Cmd.FACEBOOK
            "instagram" in t -> Cmd.INSTAGRAM
            "email" in t || "e-mail" in t || "gmail" in t || "mail" in t.split(" ") -> Cmd.EMAIL
            "social" in t -> Cmd.SOCIAL
            "text" in t || "message" in t || "sms" in t -> Cmd.TEXT
            "phone" in t || "call" in t || "ring" in t || "dial" in t -> Cmd.PHONE
            else -> null
        }
    }

    private fun execute(said: String) {
        val cmd = parse(said) ?: return
        stopWake()
        busy = false
        val fillers = setOf("open", "the", "call", "phone", "text", "message", "messages", "messaging", "social", "media", "please", "a", "to", "ring", "dial", "send", "go", "on", "my", "facebook", "instagram", "email", "mail", "gmail", "regular", "by", "messenger", "video")
        val leftover = said.lowercase().split(" ", ",", ".").filter { it.isNotBlank() && it !in fillers }
        val who = if (leftover.isNotEmpty()) said else null
        fun launchApp(pkgs: List<String>, title: String) {
            val i = pkgs.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
            if (i != null) startActivity(i) else android.widget.Toast.makeText(this, "$title isn't installed", android.widget.Toast.LENGTH_LONG).show()
        }
        when (cmd) {
            Cmd.PHONE -> startActivity(Intent(this, VoiceHomeActivity::class.java).apply { who?.let { putExtra("who", it) } })
            Cmd.TEXT -> startActivity(Intent(this, TextActivity::class.java).apply { who?.let { putExtra("who", it) } })
            Cmd.SOCIAL -> startActivity(Intent(this, SocialActivity::class.java))
            Cmd.FACEBOOK -> launchApp(listOf("com.facebook.katana", "com.facebook.lite"), "Facebook")
            Cmd.INSTAGRAM -> launchApp(listOf("com.instagram.android"), "Instagram")
            Cmd.EMAIL -> launchApp(listOf("com.google.android.gm", "com.google.android.gm.lite"), "Email")
        }
    }

    override fun onStart() {
        super.onStart()
        active = true
        busy = false
        render()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 5000)
        val fresh = Missed.unspoken(this)
        if (fresh.isNotEmpty()) {
            Missed.markSpoken(this)
            busy = true
            talker?.say("You missed a call from " + fresh.map { it.name }.distinct().joinToString(" and ") + ".") {
                busy = false
                handler.postDelayed({ startWake() }, 400)
            }
        } else {
            handler.postDelayed({ startWake() }, 600)
        }
    }

    override fun onStop() {
        active = false
        stopWake()
        handler.removeCallbacksAndMessages(null)
        talker?.stop()
        super.onStop()
    }

    override fun onDestroy() {
        talker?.shutdown()
        super.onDestroy()
    }

    private fun greeting(): String {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return when { h < 12 -> "Good morning"; h < 18 -> "Good afternoon"; else -> "Good evening" }
    }

    private fun card(emoji: String, title: String, sub: String, color: Int, go: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(28).toFloat() }
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(8)) }
            setOnClickListener { go() }
        }
        row.addView(TextView(this).apply {
            text = emoji
            textSize = 34f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(color); shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
        })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(16) }
        }
        col.addView(TextView(this).apply {
            text = title; textSize = 28f; setTextColor(Colors.ink)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        })
        col.addView(TextView(this).apply { text = sub; textSize = 16f; setTextColor(Colors.grey) })
        row.addView(col)
        return row
    }

    private fun render() {
        content.removeAllViews()
        shown = stateKey()
        content.addView(label(greeting(), 32f, Colors.pink, bold = true))
        content.addView(label(clock(), 20f, Colors.grey).apply { setPadding(0, 0, 0, dp(4)) })
        hintView = label(if (Prefs.wake(this)) "🎤 Say “Hey Ali”, then Phone, Text messages, or Social media" else "Tap a button below", 18f, Colors.grey)
            .apply { setPadding(dp(8), 0, dp(8), dp(8)) }
        content.addView(hintView)

        if (SignalWatcher.signalOk(this) == false) {
            content.addView(label("⚠️ NO PHONE SIGNAL\nCalls can't come in right now", 24f, Colors.red, bold = true).apply {
                setPadding(0, dp(8), 0, dp(12))
            })
        }
        val missed = Missed.list(this)
        if (missed.isNotEmpty()) {
            val fmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
            missed.take(3).forEach { m ->
                content.addView(label("📵 Missed call: ${m.name} (${fmt.format(java.util.Date(m.time))})", 22f, Colors.red, bold = true).apply {
                    setPadding(0, dp(8), 0, dp(4))
                })
                if (m.number.isNotBlank()) {
                    content.addView(bigButton("Call back ${m.name}", Colors.green, 26f, 96).apply {
                        setOnClickListener {
                            Missed.remove(this@HomeActivity, m.number)
                            try {
                                getSystemService(android.telecom.TelecomManager::class.java)
                                    .placeCall(android.net.Uri.fromParts("tel", m.number, null), Bundle())
                            } catch (_: Exception) { }
                            render()
                        }
                    })
                }
            }
            content.addView(bigButton("Dismiss missed calls", Colors.grey, 18f, 52).apply {
                setOnClickListener { Missed.clear(this@HomeActivity); render() }
            })
        }

        content.addView(bigButton("🎤  Tap and say what you want", Colors.green, 20f, 72).apply {
            setOnClickListener { stopWake(); handler.removeCallbacksAndMessages(null); heardWake("") }
        })
        content.addView(card("📞", "Phone", "Call someone", Colors.green) { startActivity(Intent(this, VoiceHomeActivity::class.java)) })
        content.addView(card("💬", "Text messages", "Send a text", Colors.blue) { startActivity(Intent(this, TextActivity::class.java)) })
        content.addView(card("📱", "Social media", "Facebook, Instagram, email", Color.parseColor("#7B5FC7")) {
            startActivity(Intent(this, SocialActivity::class.java))
        })

        val help = Prefs.help(this)
        if (help != null) {
            content.addView(bigButton("🆘  Call ${help.first} for help", Colors.red, 24f, 96).apply {
                setOnClickListener {
                    try {
                        if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                            getSystemService(android.telecom.TelecomManager::class.java)
                                .placeCall(android.net.Uri.fromParts("tel", help.second, null), Bundle())
                    } catch (_: Exception) { }
                }
            })
        }
        content.addView(bigButton("⚙  Setup", Colors.grey, 18f, 56).apply {
            setOnClickListener { startActivity(Intent(this@HomeActivity, MainActivity::class.java)) }
        })
        content.addView(versionLabel())
    }
}
