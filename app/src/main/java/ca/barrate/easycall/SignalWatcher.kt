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
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.TelephonyManager

/**
 * Keeps an eye on the phone signal. If there is none for 20 seconds it plays a loud alarm sound
 * (different from the ringtone), says so out loud, and repeats every 3 minutes until it is back.
 */
class SignalWatcher : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val upHandler = Handler(Looper.getMainLooper())
    private var talker: Talker? = null
    private var alarm: Ringtone? = null
    private var lost = false
    private var alarmed = false

    private var wifi = false
    private var lastLogged = ""
    private var operator = ""
    private var serviceStateName = "?"

    private fun netName(t: Int) = when (t) {
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        20 -> "5G"
        TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_HSPAP -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
        TelephonyManager.NETWORK_TYPE_UNKNOWN -> "none"
        else -> "type$t"
    }

    private fun snapshot(): String {
        var bars = "?"
        var net = "?"
        var data = "?"
        try {
            val tm = getSystemService(TelephonyManager::class.java)
            bars = (tm.signalStrength?.level ?: -1).toString() + "/4"
            net = netName(tm.dataNetworkType)
            data = when (tm.dataState) {
                TelephonyManager.DATA_CONNECTED -> "connected"
                TelephonyManager.DATA_CONNECTING -> "connecting"
                TelephonyManager.DATA_DISCONNECTED -> "off"
                else -> "other"
            }
        } catch (_: Exception) { }
        return "voice=$serviceStateName bars=$bars net=$net data=$data wifi=${if (wifi) "on" else "off"}" +
            (if (operator.isNotBlank()) " carrier=$operator" else "")
    }

    /** Writes a line to the log only when something changed. */
    private fun logChange(why: String) {
        val snap = snapshot()
        SignalLog.lastSnapshot = snap
        if (snap != lastLogged) {
            lastLogged = snap
            SignalLog.add(this, "$why: $snap")
        }
    }

    @Suppress("DEPRECATION")
    private val listener = object : PhoneStateListener() {
        override fun onServiceStateChanged(serviceState: ServiceState?) {
            val s = serviceState ?: return
            serviceStateName = when (s.state) {
                ServiceState.STATE_IN_SERVICE -> "OK"
                ServiceState.STATE_OUT_OF_SERVICE -> "NO_SERVICE"
                ServiceState.STATE_EMERGENCY_ONLY -> "EMERGENCY_ONLY"
                ServiceState.STATE_POWER_OFF -> "RADIO_OFF"
                else -> "?"
            }
            operator = s.operatorAlphaLong ?: ""
            logChange("service")
            onState(s.state == ServiceState.STATE_IN_SERVICE)
        }
        override fun onSignalStrengthsChanged(signalStrength: android.telephony.SignalStrength?) { logChange("bars") }
        override fun onDataConnectionStateChanged(state: Int, networkType: Int) { logChange("data") }
    }

    private val netCallback = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
            val w = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            if (w != wifi) { wifi = w; logChange("wifi") }
        }
        override fun onLost(network: android.net.Network) {
            if (wifi) { wifi = false; logChange("wifi") }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("watch", "Signal watcher", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("nosignal", "No signal warning", NotificationManager.IMPORTANCE_HIGH))
        val n = baseNote("Watching the phone signal")
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, n)
        talker = Talker(this, always = true)
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            @Suppress("DEPRECATION")
            getSystemService(TelephonyManager::class.java).listen(
                listener,
                PhoneStateListener.LISTEN_SERVICE_STATE or PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or
                    PhoneStateListener.LISTEN_DATA_CONNECTION_STATE
            )
        }
        try { getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(netCallback) } catch (_: Exception) { }
        SignalLog.add(this, "watcher started")
        upHandler.removeCallbacksAndMessages(null)
        upHandler.postDelayed(object : Runnable {
            override fun run() { try { Updater.autoTick(this@SignalWatcher) } catch (_: Exception) { }; upHandler.postDelayed(this, 30 * 60_000L) }
        }, 60_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun baseNote(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "watch")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("Ali's App")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun onState(inService: Boolean) {
        if (!Prefs.signalAlarm(this)) return
        if (!inService) {
            if (lost) return
            lost = true
            handler.postDelayed({ sound() }, 20_000)
        } else {
            val wasAlarmed = alarmed
            lost = false
            alarmed = false
            handler.removeCallbacksAndMessages(null)
            stopAlarm()
            getSystemService(NotificationManager::class.java).cancel(WARN_ID)
            getSystemService(NotificationManager::class.java).notify(ID, baseNote("Phone signal OK"))
            if (wasAlarmed) talker?.say("Your phone signal is back.") { }
        }
    }

    private fun sound() {
        if (!lost) return
        if (CallHolder.call == null) {
            alarmed = true
            getSystemService(NotificationManager::class.java).notify(
                WARN_ID,
                Notification.Builder(this, "nosignal")
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle("No phone signal")
                    .setContentText("Calls can't come in right now.")
                    .setOngoing(true)
                    .build()
            )
            try {
                stopAlarm()
                val r = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                r.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                r.play()
                alarm = r
                handler.postDelayed({ stopAlarm() }, 6000)
            } catch (_: Exception) { }
            handler.postDelayed({
                talker?.say("Warning. No phone signal. Calls can't reach you.") { }
            }, 6200)
        }
        handler.postDelayed({ sound() }, 180_000)
    }

    private fun stopAlarm() { try { alarm?.stop() } catch (_: Exception) { }; alarm = null }

    override fun onDestroy() {
        @Suppress("DEPRECATION")
        try { getSystemService(TelephonyManager::class.java).listen(listener, PhoneStateListener.LISTEN_NONE) } catch (_: Exception) { }
        try { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(netCallback) } catch (_: Exception) { }
        handler.removeCallbacksAndMessages(null)
        upHandler.removeCallbacksAndMessages(null)
        stopAlarm()
        talker?.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val ID = 4201
        private const val WARN_ID = 4202

        fun start(ctx: Context) {
            try { ctx.startForegroundService(Intent(ctx, SignalWatcher::class.java)) } catch (_: Exception) { }
        }

        /** true = signal ok, false = none, null = unknown (no permission). */
        fun signalOk(ctx: Context): Boolean? {
            return try {
                if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) null
                else ctx.getSystemService(TelephonyManager::class.java).serviceState?.let { it.state == ServiceState.STATE_IN_SERVICE }
            } catch (_: Exception) { null }
        }
    }
}
