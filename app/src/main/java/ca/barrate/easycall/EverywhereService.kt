package ca.barrate.easycall

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telephony.TelephonyManager

/**
 * "Hey Ali" while she is in another app. It only listens when Ali's App is not on screen, no call is going,
 * and the offline voice is installed. The command after "Hey Ali" brings her back to Ali's App (home, phone,
 * text messages, apps, or an app's name).
 */
class EverywhereService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var vosk: VoskWake? = null
    private var listening = false
    private var busy = false
    private var command: VoskCommand? = null

    private val poll = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, 2000)
        }
    }

    private fun callIdle(): Boolean = try {
        getSystemService(TelephonyManager::class.java).callState == TelephonyManager.CALL_STATE_IDLE
    } catch (_: Exception) { true }

    private var lastWhy = ""

    private fun check() {
        if (!Prefs.everywhere(this)) { SignalLog.dbg(this, "HEYALI", "everywhere: switch is off, stopping"); stopSelf(); return }
        val why = "busy=$busy appOnScreen=${App.visible} callIdle=${callIdle()} extCall=${ExtCalls.current != null} voice=${VoskWake.available(this)} mic=${checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED}"
        if (why != lastWhy) { lastWhy = why; SignalLog.dbg(this, "HEYALI", "everywhere: $why") }
        val want = !busy && App.visible == 0 && callIdle() && ExtCalls.current == null &&
            VoskWake.available(this) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (want && !listening) {
            listening = true
            val v = vosk ?: VoskWake(this) { handler.post { woke() } }.also { vosk = it }
            v.start()
        } else if (!want && listening) {
            listening = false
            vosk?.stop()
        }
    }

    private fun woke() {
        if (busy) return
        busy = true; listening = false
        vosk?.stop()
        SignalLog.dbg(this, "HEYALI", "everywhere: woke")
        val c = VoskCommand(this).also { command?.stop(); command = it }
        val names = Apps.shown(this).map { it.label }
        // One ding, right when she is meant to speak. The listening starts after it, so the ding isn't heard as a word.
        Ding.playLoud(this)
        handler.postDelayed({
            SignalLog.dbg(this, "HEYALI", "everywhere: listening for the command")
            c.listen(names, 7000) { said -> handle(said) }
        }, Ding.WAIT_MS)
    }

    private fun handle(said: String) {
        val cmd = Nav.parse(said)
        SignalLog.dbg(this, "HEYALI", "everywhere: heard '$said' -> $cmd")
        if (cmd != null) {
            // Back to Ali's App first, so the next screen is allowed to open on top of it.
            val viaHelper = MessengerCallClicker.goHome()
            SignalLog.dbg(this, "HEYALI", "everywhere: went home with the helper = $viaHelper" + if (viaHelper) "" else " (helper is off, Android may block this)")
            if (!viaHelper) try { startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { SignalLog.dbg(this, "HEYALI", "could not open: ${e.message}") }
            if (cmd != Nav.Cmd.HOME) handler.postDelayed({ Nav.execute(this, cmd, said) }, 900)
        }
        handler.postDelayed({ busy = false }, 1500)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("everywhere", "Hey Ali everywhere", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 3, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "everywhere")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Hey Ali is listening")
            .setContentText("Say “Hey Ali, go home” in any app")
            .setContentIntent(pi).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(7, n)
        } catch (e: Exception) {
            SignalLog.dbg(this, "HEYALI", "everywhere couldn't start: ${e.javaClass.simpleName}")
            stopSelf(); return START_NOT_STICKY
        }
        SignalLog.dbg(this, "HEYALI", "everywhere: service started")
        handler.removeCallbacks(poll)
        handler.post(poll)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        SignalLog.dbg(this, "HEYALI", "everywhere: service stopped")
        handler.removeCallbacksAndMessages(null)
        vosk?.stop(); command?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        /** Call only while Ali's App is on screen (Android does not let a microphone service start from the background). */
        fun startIfWanted(c: Context) {
            if (!Prefs.everywhere(c)) { SignalLog.dbg(c, "HEYALI", "everywhere: not started, the switch in Settings is off"); return }
            if (!VoskWake.available(c)) { SignalLog.dbg(c, "HEYALI", "everywhere: not started, offline voice is not installed"); return }
            if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { SignalLog.dbg(c, "HEYALI", "everywhere: not started, no microphone permission"); return }
            try { c.startForegroundService(Intent(c, EverywhereService::class.java)) } catch (e: Exception) { SignalLog.dbg(c, "HEYALI", "everywhere: could not start: ${e.javaClass.simpleName}") }
        }
        fun stop(c: Context) { try { c.stopService(Intent(c, EverywhereService::class.java)) } catch (_: Exception) { } }
    }
}
