package ca.barrate.easycall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Gets every incoming text while Ali's App is her texting app. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val byAddress = LinkedHashMap<String, StringBuilder>()
        var sentAt = System.currentTimeMillis()
        for (p in parts) {
            val a = p.originatingAddress ?: "Unknown"
            byAddress.getOrPut(a) { StringBuilder() }.append(p.messageBody ?: "")
            sentAt = p.timestampMillis
        }
        for ((address, body) in byAddress) {
            Sms.store(context, address, body.toString(), sentAt)
            SignalLog.dbg(context, "SMS", "received from $address")
            Sms.notifyNew(context, address, body.toString())
        }
    }
}

/** Android needs this to exist for a texting app. Picture and group messages are not handled yet, so she is told one came. */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SignalLog.dbg(context, "SMS", "a picture or group message arrived (not supported yet)")
        Sms.notifyPicture(context)
    }
}

/** "Reply by text" from the incoming call screen. Needed for a texting app; Ali's App does not use it. */
class RespondViaMessageService : android.app.Service() {
    override fun onBind(intent: Intent?): android.os.IBinder? = null
}
