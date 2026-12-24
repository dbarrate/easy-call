package ca.barrate.easycall

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager

/** Her text messages: reading, sending, and the notification for a new one. */
object Sms {
    class Msg(val id: Long, val thread: Long, val address: String, val body: String, val date: Long, val incoming: Boolean, val read: Boolean)
    class Thread(val id: Long, val address: String, val last: Msg, val unread: Int)

    const val CHANNEL = "texts"

    fun canRead(c: Context) = c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun isDefault(c: Context): Boolean = try {
        c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)
    } catch (_: Exception) { false }

    /** Her name for a number: her own list first, then the phone's contacts, then the number itself. */
    fun nameFor(c: Context, address: String): String {
        Prefs.nameFor(c, address)?.let { return it }
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED && address.any { it.isDigit() }) {
            try {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
                c.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0)?.takeIf { n -> n.isNotBlank() }?.let { n -> return n }
                }
            } catch (_: Exception) { }
        }
        return address.ifBlank { "Unknown" }
    }

    private fun read(c: android.database.Cursor): Msg = Msg(
        c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getString(3) ?: "", c.getLong(4),
        c.getInt(5) == Telephony.Sms.MESSAGE_TYPE_INBOX, c.getInt(6) == 1,
    )

    private val cols = arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ)

    /** Newest conversations first. */
    fun threads(c: Context, max: Int = 40): List<Thread> {
        if (!canRead(c)) return emptyList()
        val last = LinkedHashMap<Long, Msg>()
        val unread = HashMap<Long, Int>()
        try {
            c.contentResolver.query(Telephony.Sms.CONTENT_URI, cols, null, null, "date DESC LIMIT 600")?.use {
                while (it.moveToNext()) {
                    val m = read(it)
                    if (m.thread !in last) last[m.thread] = m
                    if (m.incoming && !m.read) unread[m.thread] = (unread[m.thread] ?: 0) + 1
                }
            }
        } catch (_: Exception) { }
        return last.values.take(max).map { Thread(it.thread, it.address, it, unread[it.thread] ?: 0) }
    }

    fun messages(c: Context, thread: Long, max: Int = 80): List<Msg> {
        if (!canRead(c)) return emptyList()
        val out = ArrayList<Msg>()
        try {
            c.contentResolver.query(Telephony.Sms.CONTENT_URI, cols, "thread_id=?", arrayOf(thread.toString()), "date DESC LIMIT $max")?.use {
                while (it.moveToNext()) out.add(read(it))
            }
        } catch (_: Exception) { }
        return out.reversed()
    }

    fun unreadCount(c: Context): Int {
        if (!canRead(c)) return 0
        return try {
            c.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID), "read=0", null, null)?.use { it.count } ?: 0
        } catch (_: Exception) { 0 }
    }

    fun markRead(c: Context, thread: Long) {
        if (!isDefault(c)) return
        try {
            c.contentResolver.update(
                Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) },
                "thread_id=? AND read=0", arrayOf(thread.toString())
            )
            cancelNotification(c)
        } catch (_: Exception) { }
    }

    fun threadFor(c: Context, address: String): Long = try {
        Telephony.Threads.getOrCreateThreadId(c, address)
    } catch (_: Exception) { 0L }

    /** Sends a text and, when this is her texting app, files it in her conversation. Returns false if it could not be sent. */
    fun send(c: Context, address: String, text: String): Boolean {
        if (c.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            val sms = c.getSystemService(SmsManager::class.java)
            val number = address.filter { it.isDigit() || it == '+' }
            sms.sendMultipartTextMessage(number, null, sms.divideMessage(text), null, null)
            if (isDefault(c)) {
                c.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, number)
                    put(Telephony.Sms.BODY, text)
                    put(Telephony.Sms.DATE, System.currentTimeMillis())
                    put(Telephony.Sms.READ, 1)
                    put(Telephony.Sms.SEEN, 1)
                    put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                })
            }
            SignalLog.dbg(c, "SMS", "sent to $number (default app: ${isDefault(c)})")
            true
        } catch (e: Exception) {
            SignalLog.dbg(c, "SMS", "send failed: ${e.javaClass.simpleName} ${e.message}")
            false
        }
    }

    fun store(c: Context, address: String, body: String, sentAt: Long) {
        try {
            c.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.DATE_SENT, sentAt)
                put(Telephony.Sms.READ, 0)
                put(Telephony.Sms.SEEN, 0)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            })
        } catch (e: Exception) {
            SignalLog.dbg(c, "SMS", "couldn't store incoming text: ${e.message}")
        }
    }

    private const val NOTIF_ID = 51

    /** Says in the Activity log whether Android will actually show and sound the text alert. */
    fun alertState(c: Context): String {
        val nm = c.getSystemService(NotificationManager::class.java)
        val ch = nm.getNotificationChannel(CHANNEL)
        val on = nm.areNotificationsEnabled()
        return "notifications ${if (on) "on" else "OFF"}, channel importance ${ch?.importance ?: "none yet"}, do-not-disturb filter ${nm.currentInterruptionFilter}"
    }

    fun notifyNew(c: Context, address: String, body: String) {
        SignalLog.dbg(c, "SMS", "alert: " + alertState(c))
        // Our own ding and buzz, so she is told even when the phone's notification sound is off or turned down.
        Ding.playLoud(c)
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Text messages", NotificationManager.IMPORTANCE_HIGH))
        val open = Intent(c, ThreadActivity::class.java)
            .putExtra("address", address)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(c, 2, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(NOTIF_ID, android.app.Notification.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Text from " + nameFor(c, address))
            .setContentText(body)
            .setStyle(android.app.Notification.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build())
    }

    fun notifyPicture(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Text messages", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(NOTIF_ID + 1, android.app.Notification.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("A picture or group message arrived")
            .setContentText("Ali's App can't show these yet.")
            .setAutoCancel(true)
            .build())
    }

    fun cancelNotification(c: Context) {
        try { c.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID) } catch (_: Exception) { }
    }
}
