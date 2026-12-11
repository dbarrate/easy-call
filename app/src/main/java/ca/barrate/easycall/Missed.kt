package ca.barrate.easycall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Remembers missed calls until she calls back or dismisses them. Stored as name|number|time|spoken. */
object Missed {
    class Entry(val name: String, val number: String, val time: Long, val spoken: Boolean)

    private fun sp(c: Context) = c.getSharedPreferences("easycall", Context.MODE_PRIVATE)

    fun list(c: Context): List<Entry> =
        sp(c).getString("missed", "")!!.split("\n").filter { it.count { ch -> ch == '|' } >= 3 }.map {
            val p = it.split("|")
            Entry(p[0], p[1], p[2].toLongOrNull() ?: 0L, p[3] == "1")
        }

    private fun save(c: Context, l: List<Entry>) {
        sp(c).edit().putString("missed", l.joinToString("\n") {
            it.name.replace("|", " ").replace("\n", " ") + "|" + it.number.replace("|", "") + "|" + it.time + "|" + (if (it.spoken) "1" else "0")
        }).apply()
    }

    fun add(c: Context, name: String, number: String) {
        val l = list(c).toMutableList()
        l.add(0, Entry(name, number, System.currentTimeMillis(), false))
        save(c, l.take(5))
        notify(c, name)
    }

    fun unspoken(c: Context) = list(c).filter { !it.spoken }

    fun markSpoken(c: Context) = save(c, list(c).map { Entry(it.name, it.number, it.time, true) })

    fun remove(c: Context, number: String) {
        val k = number.filter { it.isDigit() }.takeLast(10)
        save(c, list(c).filter { it.number.filter { ch -> ch.isDigit() }.takeLast(10) != k || k.isEmpty() })
        if (list(c).isEmpty()) c.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
    }

    fun clear(c: Context) {
        save(c, emptyList())
        c.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
    }

    private const val NOTE_ID = 4101

    private fun notify(c: Context, name: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("missed", "Missed calls", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, VoiceHomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(c, "missed")
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle("Missed call")
            .setContentText("You missed a call from $name")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify(NOTE_ID, n) } catch (_: Exception) { }
    }
}
