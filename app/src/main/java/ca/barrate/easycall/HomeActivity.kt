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

/** Her main screen: Phone, Text messages, Apps. */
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
        setTheme(Themes.activityStyle(this))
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
        if (ExtCalls.current != null) return
        if (VoskWake.available(this)) {
            val v = vosk ?: VoskWake(this) { handler.post { heardWake("") } }.also { vosk = it }
            hint("🎤 Say “Hey Ali”, then Phone, Text messages, or Apps", Colors.green)
            v.start()
            return
        }
        val w = wake ?: WakeListener(this) { rest -> handler.post { heardWake(rest) } }.also { wake = it }
        if (!w.available()) { hint("Voice isn't available on this phone"); return }
        hint("🎤 Say “Hey Ali”, then Phone, Text messages, or Apps", Colors.green)
        setQuiet(true)
        w.start()
    }

    private fun setQuiet(on: Boolean) = Quiet.set(this, on)

    private fun stopWake() { setQuiet(false); vosk?.stop(); wake?.stop(); oneShot?.cancelRetries(); oneShot?.stop() }


    private fun heardWake(rest: String) {
        if (!active) return
        SignalLog.dbg(this, "HEYALI", "HomeActivity: woke, rest='$rest'")
        busy = true
        setQuiet(false)
        if (parse(rest) != null) { execute(rest); return }
        hint("Yes? I'm listening…", Colors.pink)
        Ding.play()
        val l = oneShot ?: return
        l.onReady = { hint("🎤 LISTENING… say what you want", Colors.red) }
        handler.postDelayed({
            if (active) l.start { results, _ ->
                val said = results?.firstOrNull() ?: ""
                if (parse(said) != null) execute(said) else { retry(said) }
            }
        }, Ding.WAIT_MS)
    }

    private fun retry(said: String) {
        SignalLog.dbg(this, "HEYALI", "HomeActivity: didn't understand '$said'")
        hint("Sorry, I didn't get that", Colors.red)
        talker?.say("Sorry. Say phone, text messages, or social media.") {
            busy = false
            handler.postDelayed({ startWake() }, 500)
        }
    }

    private fun parse(s: String): Nav.Cmd? = Nav.parse(s)?.takeIf { it != Nav.Cmd.HOME }

    private fun execute(said: String) {
        val cmd = parse(said) ?: return
        SignalLog.dbg(this, "HEYALI", "HomeActivity: heard '$said' -> $cmd")
        stopWake()
        busy = false
        Nav.execute(this, cmd, said)
    }

    /** This is her home screen: Back should do nothing here, not close it. */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() { }

    override fun onStart() {
        super.onStart()
        SignalLog.dbg(this, "SCREEN", "Home opened (voice engine: ${if (VoskWake.available(this)) "Vosk" else "phone speech"})")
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
            background = GradientDrawable().apply { setColor(Colors.card); setStroke(dp(1), Colors.cardLine); cornerRadius = dp(28).toFloat() }
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(8)) }
            setOnClickListener { go() }
        }
        row.addView(TextView(this).apply {
            text = emoji
            textSize = 34f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(Colors.gold); shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
        })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(16) }
        }
        col.addView(TextView(this).apply {
            text = title; textSize = 28f; setTextColor(Colors.ink)
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
        })
        col.addView(TextView(this).apply { text = sub; textSize = 16f; setTextColor(Colors.grey) })
        row.addView(col)
        return row
    }

    private fun render() {
        content.removeAllViews()
        shown = stateKey()
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        heading.addView(label(greeting(), 32f, Colors.pink, bold = true).apply { gravity = Gravity.START })
        heading.addView(label(clock(), 20f, Colors.grey).apply { gravity = Gravity.START; setPadding(0, 0, 0, dp(4)) })
        top.addView(heading)
        top.addView(TextView(this).apply {
            text = "⚙ Settings"
            textSize = 16f
            setTextColor(Colors.ink)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { setColor(Colors.card); setStroke(dp(1), Colors.gold); cornerRadius = dp(20).toFloat() }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) }
            setOnClickListener { startActivity(Intent(this@HomeActivity, MainActivity::class.java)) }
        })
        content.addView(top)
        hintView = label(if (Prefs.wake(this)) "🎤 Say “Hey Ali”, then Phone, Text messages, or Apps" else "Tap a button below", 18f, Colors.grey)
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
            content.addView(softButton("Dismiss missed calls", 18f, 52).apply {
                setOnClickListener { Missed.clear(this@HomeActivity); render() }
            })
        }

        EverywhereService.startIfWanted(this)
        Apps.shown(this)   // lets "Hey Ali, open Factor" work from here
        content.addView(card("📞", "Phone", "Call someone", Colors.green) { startActivity(Intent(this, VoiceHomeActivity::class.java)) })
        val unread = Sms.unreadCount(this)
        content.addView(card("💬", "Text messages", if (unread > 0) "● $unread new" else "Read and send texts", Colors.blue) { startActivity(Intent(this, MessagesActivity::class.java)) })
        content.addView(card("🧩", "Apps", "Factor, Facebook, banking and more", Color.parseColor("#7B5FC7")) {
            startActivity(Intent(this, SocialActivity::class.java))
        })

        content.addView(versionLabel())
    }
}
