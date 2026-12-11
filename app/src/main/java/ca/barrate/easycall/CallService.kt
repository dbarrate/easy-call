package ca.barrate.easycall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/**
 * Android hands every call (incoming and outgoing) to this service once Easy Call
 * is the phone app. It opens our big-button call screen.
 */
class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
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
        if (call.state == Call.STATE_RINGING) showIncoming() else openCallScreen()
        CallHolder.changed()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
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
