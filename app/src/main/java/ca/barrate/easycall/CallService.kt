package ca.barrate.easycall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.telecom.InCallService
import android.telecom.VideoProfile

/**
 * Android hands every call (incoming and outgoing) to this service once Ali's App
 * is the phone app. It opens our big-button call screen.
 */
class CallService : InCallService() {

    private val handler = Handler(Looper.getMainLooper())
    private val buzzerCalls = mutableSetOf<Call>()
    private val autoCalls = mutableSetOf<Call>()
    private var ringtone: Ringtone? = null

    /** We play the ringtone ourselves (the phone's normal ringtone, follows silent/vibrate mode). */
    private fun startRinging() {
        if (ringtone?.isPlaying == true) return
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            isLooping = true
            play()
        }
    }

    private fun stopRinging() {
        ringtone?.stop()
        ringtone = null
    }

    /** Door buzzer: once connected, wait 10 seconds (so she can talk), then press the digit. */
    private fun runBuzzer(call: Call) {
        val digit = Prefs.buzzDigit(this).firstOrNull() ?: '9'
        SignalLog.call(this, "buzzer: connected, will press $digit in 10 seconds")
        fun press(label: String) {
            if (call.state == Call.STATE_ACTIVE) {
                SignalLog.call(this, "buzzer: pressing $digit ($label)")
                call.playDtmfTone(digit)
                handler.postDelayed({ call.stopDtmfTone() }, 1000)
            } else SignalLog.call(this, "buzzer: call not active at $label, skipped")
        }
        handler.postDelayed({ press("first") }, 10000)
        handler.postDelayed({ press("second") }, 14000)
    }

    private fun wantsSpeaker(call: Call) = call in autoCalls || Prefs.speaker(this)

    private fun forceSpeaker() {
        @Suppress("DEPRECATION")
        setAudioRoute(CallAudioState.ROUTE_SPEAKER)
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (call in buzzerCalls && state == Call.STATE_ACTIVE) runBuzzer(call)
            if (wantsSpeaker(call) && (state == Call.STATE_DIALING || state == Call.STATE_CONNECTING)) {
                forceSpeaker()
            }
            if (wantsSpeaker(call) && state == Call.STATE_ACTIVE) {
                forceSpeaker()
                // The phone sometimes moves audio back to the earpiece right after connecting.
                handler.postDelayed({
                    if (call.state == Call.STATE_ACTIVE) forceSpeaker()
                }, 1000)
            }
            if (state != Call.STATE_RINGING) { stopRinging(); cancelIncomingNotification() }
            if (state == Call.STATE_ACTIVE) SignalLog.call(this@CallService, "connected")
            if (state == Call.STATE_DISCONNECTED && call in ringedCalls) {
                val code = call.details?.disconnectCause?.code
                SignalLog.call(this@CallService, "ended, cause=" + (if (code == android.telecom.DisconnectCause.MISSED) "MISSED" else code.toString()))
            }
            if (state == Call.STATE_DISCONNECTED && call in ringedCalls &&
                call.details?.disconnectCause?.code == android.telecom.DisconnectCause.MISSED) {
                val num = call.details?.handle?.schemeSpecificPart ?: ""
                Missed.add(this@CallService, Prefs.nameFor(this@CallService, num) ?: call.details?.contactDisplayName ?: num.ifBlank { "an unknown number" }, num)
            }
            CallHolder.changed()
        }
    }

    private val ringedCalls = mutableSetOf<Call>()

    override fun onCallAdded(call: Call) {
        CallHolder.call = call
        CallHolder.service = this
        call.registerCallback(callback)
        val number = call.details.handle?.schemeSpecificPart
        SignalLog.call(this, (if (call.state == Call.STATE_RINGING) "ringing from " else "outgoing to ") + (Prefs.nameFor(this, number) ?: number ?: "unknown"))
        if (call.state == Call.STATE_RINGING) {
            ringedCalls.add(call)
            startRinging()
            showIncoming()
            val buzzer = Prefs.isBuzzer(this, number)
            SignalLog.call(this, "incoming number=$number buzzerMatch=$buzzer autoAnswerMatch=${Prefs.isAuto(this, number)} buzzerList=${Prefs.buzzNumbers(this)}")
            if (buzzer) buzzerCalls.add(call)
            if (buzzer || Prefs.isAuto(this, number)) {
                autoCalls.add(call)
                handler.postDelayed({
                    if (call.state == Call.STATE_RINGING) call.answer(VideoProfile.STATE_AUDIO_ONLY)
                }, Prefs.autoDelay(this) * 1000L)
            }
        } else {
            if (Prefs.speaker(this)) forceSpeaker()
            openCallScreen()
        }
        CallHolder.changed()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        buzzerCalls.remove(call)
        autoCalls.remove(call)
        ringedCalls.remove(call)
        stopRinging()
        if (CallHolder.call == call) CallHolder.call = null
        cancelIncomingNotification()
        CallHolder.changed()
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        // Speaker stays on for the whole call, no matter what moves the audio.
        val c = CallHolder.call
        if (c != null && c.state != Call.STATE_RINGING && c.state != Call.STATE_DISCONNECTED &&
            c.state != Call.STATE_DISCONNECTING && audioState?.route != CallAudioState.ROUTE_SPEAKER) {
            forceSpeaker()
        }
        CallHolder.changed()
    }

    private fun screenIntent(): Intent =
        Intent(this, InCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun openCallScreen() {
        try { startActivity(screenIntent()) } catch (_: Exception) { /* fall back to nothing */ }
    }

    private fun showIncoming() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Incoming calls", NotificationManager.IMPORTANCE_HIGH)
        )
        val pi = PendingIntent.getActivity(
            this, 0, screenIntent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val number = CallHolder.call?.details?.handle?.schemeSpecificPart
        val name = Prefs.nameFor(this, number) ?: CallHolder.call?.details?.contactDisplayName ?: number ?: "Unknown"
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Incoming call")
            .setContentText(name)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .build()
        nm.notify(NOTIF_ID, n)
        // Also try to open it straight away (works when the phone is unlocked).
        openCallScreen()
    }

    private fun cancelIncomingNotification() {
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    companion object {
        const val CHANNEL = "incoming"
        const val NOTIF_ID = 42
    }
}
