package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout

/** Big ANSWER / Decline screen for Messenger calls. */
class ExternalCallActivity : Activity() {

    private lateinit var root: LinearLayout
    private var voice: VoiceAnswerer? = null
    private val refresh = { runOnUiThread { render() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.activityStyle(this))
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Colors.bg)
            setPadding(dp(20), dp(40), dp(20), dp(24))
        }
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        ExtCalls.listen(refresh)
        render()
    }

    override fun onStop() {
        ExtCalls.unlisten(refresh)
        stopVoice()
        super.onStop()
    }

    private fun stopVoice() { voice?.stop(); voice = null }

    private fun answer() {
        stopVoice()
        ExtCalls.answer(this)
        finish()
    }

    private fun decline() {
        stopVoice()
        ExtCalls.decline(this)
        finish()
    }

    private fun render() {
        val call = ExtCalls.current
        if (call == null || call.answered) { stopVoice(); finish(); return }
        root.removeAllViews()
        root.addView(label(call.name, 40f, Color.WHITE, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(40) }
        })
        root.addView(label(
            if (call.video) "Messenger VIDEO call" else "Messenger call", 26f, Colors.gold
        ).apply { setPadding(0, dp(12), 0, 0) })
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(bigButton("ANSWER", Colors.green, 40f, 150).apply { setOnClickListener { answer() } })
        root.addView(bigButton("Decline", Colors.red, 28f, 100).apply { setOnClickListener { decline() } })
        if (Prefs.voice(this)) {
            root.addView(label("Or just say \"answer\"", 22f, Color.LTGRAY))
            if (voice == null &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            ) {
                voice = VoiceAnswerer(this, onAnswer = { answer() }, onDecline = { decline() }).also { it.start() }
            }
        }
    }
}
