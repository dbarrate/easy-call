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
        SignalWatcher.start(this)
    }

    override fun onStart() {
        super.onStart()
        render()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 5000)
        val fresh = Missed.unspoken(this)
        if (fresh.isNotEmpty()) {
            Missed.markSpoken(this)
            talker?.say("You missed a call from " + fresh.map { it.name }.distinct().joinToString(" and ") + ".") { }
        }
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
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
        content.addView(label(clock(), 20f, Colors.grey).apply { setPadding(0, 0, 0, dp(8)) })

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
