package ca.barrate.easycall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.os.Handler
import android.os.Looper
import android.telecom.InCallService
import android.telecom.VideoProfile

/**
 * Android hands every call (incoming and outgoing) to this service once Easy Call
 * is the phone app. It opens our big-button call screen.
 */
class CallService : InCallService() {

    private val handler = Handler(Looper.getMainLooper())
    private val buzzerCalls = mutableSetOf<Call>()

    /** Door buzzer: once connected, press the digit, then hang up. */
    private fun runBuzzer(call: Call) {
        val digit = Prefs.buzzDigit(this).firstOrNull() ?: '9'
        handler.postDelayed({
            if (call.state == Call.STATE_ACTIVE) {
                call.playDtmfTone(digit)
                handler.postDelayed({ call.stopDtmfTone() }, 400)
            }
        }, 2000)
        handler.postDelayed({
            if (call.state != Call.STATE_DISCONNECTED) call.disconnect()
        }, 6000)
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (call in buzzerCalls) {
                if (state == Call.STATE_ACTIVE) runBuzzer(call)
                return
            }
            if (state == Call.STATE_ACTIVE && Prefs.speaker(this@CallService)) {
                @Suppress("DEPRECATION")
                setAudioRoute(CallAudioState.ROUTE_SPEAKER)
            }
            if (state != Call.STATE_RINGING) cancelIncomingNotification()
            CallHolder.changed()
        }
    }

    override fun onCallAdded(call: Call) {
        CallHolder.call = call
        CallHolder.service = this
        call.registerCallback(callback)
        val number = call.details.handle?.schemeSpecificPart
        if (call.state == Call.STATE_RINGING && Prefs.isBuzzer(this, number)) {
            buzzerCalls.add(call)
            call.answer(VideoProfile.STATE_AUDIO_ONLY)
        } else if (call.state == Call.STATE_RINGING) showIncoming() else openCallScreen()
        CallHolder.changed()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        buzzerCalls.remove(call)
        if (CallHolder.call == call) CallHolder.call = null
        cancelIncomingNotification()
        CallHolder.changed()
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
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
