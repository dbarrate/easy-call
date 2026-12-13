package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One conversation: big readable bubbles, read aloud, and reply by voice or keyboard. */
class ThreadActivity : Activity() {

    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private var talker: Talker? = null
    private var reader: Talker? = null
    private var heyAli: HeyAli? = null
    private var listener: OneShotListener? = null
    private var address = ""
    private var thread = 0L
    private var draft = ""
    private var listening = false
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.activityStyle(this))
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        reader = Talker(this, always = true)
        listener = OneShotListener(this)
        heyAli = HeyAli(this, talker!!, null, "Home, Phone, Text messages, or Social media")
        readIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        render()
    }

    private fun readIntent(i: Intent) {
        val data = i.data
        address = when {
            i.hasExtra("address") -> i.getStringExtra("address") ?: ""
            data != null && (data.scheme == "sms" || data.scheme == "smsto" || data.scheme == "mms" || data.scheme == "mmsto") -> data.schemeSpecificPart?.substringBefore('?') ?: ""
            else -> ""
        }
        thread = i.getLongExtra("thread", 0L)
        if (thread == 0L && address.isNotBlank()) thread = Sms.threadFor(this, address)
        i.getStringExtra("sms_body")?.let { draft = it }
    }

    override fun onResume() {
        super.onResume()
        SignalLog.dbg(this, "SCREEN", "Thread opened")
        Sms.markRead(this, thread)
        render()
        scroll.post { scroll.fullScroll(android.view.View.FOCUS_DOWN) }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) heyAli?.start()
    }

    override fun onPause() {
        heyAli?.stop(); talker?.stop(); reader?.stop()
        listener?.cancelRetries(); listener?.stop()
        listening = false
        super.onPause()
    }

    override fun onDestroy() { talker?.shutdown(); reader?.shutdown(); super.onDestroy() }

    private fun time(t: Long): String {
        val sameDay = SimpleDateFormat("yyyyMMdd", Locale.US).let { it.format(Date(t)) == it.format(Date()) }
        return SimpleDateFormat(if (sameDay) "h:mm a" else "MMM d, h:mm a", Locale.getDefault()).format(Date(t))
    }

    private fun render() {
        content.removeAllViews()
        val name = Sms.nameFor(this, address)
        content.addView(softButton("←  All messages", 18f, 56).apply { setOnClickListener { finish() } })
        content.addView(label(name, 30f, Colors.pink, bold = true).apply { setPadding(0, dp(4), 0, dp(2)) })
        heyAli?.let { content.addView(it.makeLine()) }

        val msgs = if (thread != 0L) Sms.messages(this, thread) else emptyList()
        if (msgs.isEmpty()) content.addView(label("No texts yet. Say something below.", 18f, Colors.grey))
        msgs.forEach { m ->
            val bubble = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = GradientDrawable().apply {
                    setColor(if (m.incoming) Colors.card else Colors.gold)
                    if (m.incoming) setStroke(dp(1), Colors.cardLine)
                    cornerRadius = dp(22).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = if (m.incoming) Gravity.START else Gravity.END
                    setMargins(if (m.incoming) 0 else dp(48), dp(6), if (m.incoming) dp(48) else 0, dp(6))
                }
            }
            bubble.addView(TextView(this).apply {
                text = m.body; textSize = 22f
                setTextColor(if (m.incoming) Colors.ink else Colors.bg)
            })
            bubble.addView(TextView(this).apply {
                text = time(m.date); textSize = 13f
                setTextColor(if (m.incoming) Colors.grey else Colors.bg)
            })
            content.addView(bubble)
        }

        val lastIn = msgs.lastOrNull { it.incoming }
        if (lastIn != null) {
            content.addView(softButton("🔊  Read to me", 22f, 72).apply {
                setOnClickListener { reader?.say("$name says: ${lastIn.body}") { } }
            })
        }

        content.addView(label(if (listening) "🎤 LISTENING… say your reply" else "Your reply", 20f, if (listening) Colors.red else Colors.grey).apply { setPadding(0, dp(12), 0, dp(4)) })
        val box = EditText(this).apply {
            setText(draft); setSelection(text.length)
            hint = "Type a reply"
            textSize = 24f
            setTextColor(Colors.ink)
            setHintTextColor(Colors.grey)
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
            background = GradientDrawable().apply { setColor(Colors.card); setStroke(dp(1), Colors.cardLine); cornerRadius = dp(18).toFloat() }
            setPadding(dp(16), dp(12), dp(16), dp(12))
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { draft = s?.toString() ?: "" }
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }
        content.addView(box)
        content.addView(bigButton(if (listening) "🎤  LISTENING… (tap to restart)" else "🎤  Say a reply", if (listening) Colors.red else Colors.blue, 24f, 84).apply {
            setOnClickListener { dictate() }
        })
        content.addView(bigButton("✅  Send", Colors.green, 30f, 100).apply {
            setOnClickListener { send() }
        })
    }

    private fun dictate() {
        heyAli?.stop()
        talker?.stop()
        val l = listener ?: return
        if (!l.available()) { Toast.makeText(this, "Voice isn't available on this phone", Toast.LENGTH_LONG).show(); return }
        l.cancelRetries(); l.stop()
        listening = true
        render()
        l.onPartial = { draft = it }
        l.onReady = {}
        l.start { results, err ->
            listening = false
            val said = results?.firstOrNull()
            if (said != null) draft = said.trim().replaceFirstChar { it.uppercase() }
            else Toast.makeText(this, OneShotListener.errorWords(err), Toast.LENGTH_SHORT).show()
            render()
            heyAli?.start()
        }
    }

    private fun send() {
        val text = draft.trim()
        if (text.isEmpty()) { Toast.makeText(this, "Say or type a reply first", Toast.LENGTH_SHORT).show(); return }
        if (address.isBlank()) { Toast.makeText(this, "No one to send to", Toast.LENGTH_SHORT).show(); return }
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 42)
            return
        }
        if (Sms.send(this, address, text)) {
            draft = ""
            if (thread == 0L) thread = Sms.threadFor(this, address)
            handler.postDelayed({ render(); scroll.post { scroll.fullScroll(android.view.View.FOCUS_DOWN) } }, 400)
            Toast.makeText(this, "Sent", Toast.LENGTH_SHORT).show()
        } else Toast.makeText(this, "Couldn't send the text", Toast.LENGTH_LONG).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 42 && checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) send()
    }
}
