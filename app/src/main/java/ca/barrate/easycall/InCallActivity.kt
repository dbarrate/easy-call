package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout

/** Full-screen call screen: huge Answer / Decline while ringing, huge End button during a call. */
class InCallActivity : Activity() {

    private lateinit var root: LinearLayout
    private var voice: VoiceAnswerer? = null
    private val refresh = { runOnUiThread { render() } }
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private var ending = false
    private var lastKey = ""

    /** Hangs up every call, shows "Ending call…" at once, and closes the screen even if the phone is slow. */
    private fun endCall() {
        ending = true
        stopVoice()
        android.widget.Toast.makeText(this, "Ending call…", android.widget.Toast.LENGTH_SHORT).show()
        try {
            CallHolder.service?.calls?.toList()?.forEach { it.disconnect() }
            CallHolder.call?.disconnect()
        } catch (_: Exception) { }
        render()
        ui.postDelayed({ if (!isFinishing) { CallHolder.call = null; finish() } }, 2500)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#2A1730"))
            setPadding(dp(20), dp(40), dp(20), dp(24))
        }
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        CallHolder.listen(refresh)
        render()
    }

    override fun onStop() {
        ui.removeCallbacksAndMessages(null)
        CallHolder.unlisten(refresh)
        stopVoice()
        super.onStop()
    }

    private fun answer() {
        stopVoice()
        CallHolder.call?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    private fun decline() {
        stopVoice()
        CallHolder.call?.reject(false, null)
    }

    private fun stopVoice() { voice?.stop(); voice = null }

    private fun render() {
        val call = CallHolder.call
        if (call == null) { finish(); return }
        val over = ending || call.state == Call.STATE_DISCONNECTING || call.state == Call.STATE_DISCONNECTED
        if (call.state == Call.STATE_DISCONNECTED) ui.postDelayed({ if (!isFinishing) finish() }, 1200)

        val number = call.details.handle?.schemeSpecificPart
        val name = Prefs.nameFor(this, number) ?: call.details.contactDisplayName ?: number ?: "Unknown caller"

        @Suppress("DEPRECATION")
        val routeNow = CallHolder.service?.callAudioState?.route
        val key = "$name|$number|${call.state}|$over|$routeNow"
        if (key == lastKey) return   // nothing visible changed: don't rebuild the buttons under her finger
        lastKey = key
        root.removeAllViews()
        val ringing = call.state == Call.STATE_RINGING
        val status = if (over) "Ending call…" else when (call.state) {
            Call.STATE_RINGING -> "is calling you"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"
            Call.STATE_ACTIVE -> "On the call"
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Call ended"
            else -> ""
        }

        root.addView(label(name, 40f, Color.WHITE, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(40) }
        })
        if (name != number && number != null) root.addView(label(number, 22f, Color.LTGRAY))
        root.addView(label(status, 28f, Color.parseColor("#90CAF9")).apply {
            setPadding(0, dp(12), 0, 0)
        })

        // pushes buttons to the bottom
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1, 0, 1f))

        if (over) {
            root.addView(bigButton("Call ended", Colors.grey, 36f, 140))
        } else if (ringing) {
            root.addView(bigButton("ANSWER", Colors.green, 40f, 150).apply { setOnClickListener { answer() } })
            root.addView(bigButton("Decline", Colors.red, 28f, 100).apply { setOnClickListener { decline() } })
            if (Prefs.voice(this)) {
                root.addView(label("Or just say \"answer\"", 22f, Color.LTGRAY))
                startVoice()
            }
        } else {
            stopVoice()
            @Suppress("DEPRECATION")
            val onSpeaker = CallHolder.service?.callAudioState?.route == CallAudioState.ROUTE_SPEAKER
            root.addView(
                bigButton(if (onSpeaker) "Speaker: ON (tap to turn off)" else "Speaker: off (tap to turn on)", Colors.blue, 24f, 90)
                    .apply {
                        setOnClickListener {
                            @Suppress("DEPRECATION")
                            CallHolder.service?.setAudioRoute(
                                if (onSpeaker) CallAudioState.ROUTE_EARPIECE else CallAudioState.ROUTE_SPEAKER
                            )
                        }
                    }
            )
            root.addView(bigButton("END CALL", Colors.red, 36f, 140).apply {
                setOnClickListener { endCall() }
                // End on touch-down too, so a redraw can never swallow the tap.
                setOnTouchListener { _, e ->
                    if (e.action == android.view.MotionEvent.ACTION_DOWN && !ending) endCall()
                    false
                }
            })
        }
    }

    private fun startVoice() {
        if (voice != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        voice = VoiceAnswerer(this, onAnswer = { answer() }, onDecline = { decline() }).also { it.start() }
    }
}
