package ca.barrate.easycall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Watches for Messenger's "incoming call" notification (the one with an Answer button).
 * Shows our big-button screen and, for chosen people, answers by itself.
 */
class MessengerCallListener : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private val answerRx = Regex("(?i).*(answer|accept).*")
    private val declineRx = Regex("(?i).*(decline|reject|ignore).*")

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in PACKAGES) return
        val n = sbn.notification
        val actions = n.actions ?: emptyArray()
        val answer = actions.firstOrNull { answerRx.matches(it.title ?: "") }

        val cur = ExtCalls.current
        if (answer == null) {
            // The call notification changed into "ongoing call": it was answered.
            if (cur != null && cur.key == sbn.key) endIncoming()
            return
        }
        if (cur != null && cur.key == sbn.key) return // same call, just updated

        val decline = actions.firstOrNull { declineRx.matches(it.title ?: "") }
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "Messenger"
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val sub = n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""
        val big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val video = "$title $text ${actions.joinToString(" ") { it.title ?: "" }}".contains("video", ignoreCase = true)
        val auto = Prefs.isAutoName(this, "$title $sub $text $big")

        val ext = ExtCalls.Ext(sbn.key, title, video, answer.actionIntent, decline?.actionIntent)
        ExtCalls.current = ext
        showScreen(ext)
        ExtCalls.changed()

        SignalLog.call(this, "MESSENGER ring: title='$title' text='$text' video=$video autoAnswerMatch=$auto autoNames=${Prefs.autoNames(this)}")
        if (auto && (!video || Prefs.autoVideo(this))) {
            handler.postDelayed({
                if (ExtCalls.current === ext && !ext.answered) {
                    SignalLog.call(this, "MESSENGER auto-answering '$title'")
                    ExtCalls.answer(this)
                }
            }, Prefs.autoDelay(this) * 1000L)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName !in PACKAGES) return
        if (ExtCalls.current?.key == sbn.key) endIncoming()
    }

    private fun endIncoming() {
        ExtCalls.current = null
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        ExtCalls.changed()
    }

    private fun showScreen(ext: ExtCalls.Ext) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Messenger calls", NotificationManager.IMPORTANCE_HIGH)
        )
        val intent = Intent(this, ExternalCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            this, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Messenger call")
            .setContentText(ext.name)
            .setCategory(Notification.CATEGORY_CALL)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .build()
        nm.notify(NOTIF_ID, n)
        try { startActivity(intent) } catch (_: Exception) { }
    }

    companion object {
        val PACKAGES = setOf("com.facebook.orca", "com.facebook.mlite")
        const val CHANNEL = "messenger_calls"
        const val NOTIF_ID = 43
    }
}
