package ca.barrate.easycall

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/** State for an incoming Messenger call, plus the actions we can take on it. */
object ExtCalls {
    class Ext(
        val key: String,
        val name: String,
        val video: Boolean,
        val answer: PendingIntent?,
        val decline: PendingIntent?,
    ) { var answered = false }

    var current: Ext? = null
    private val handler = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() { listeners.toList().forEach { it() } }

    private fun send(ctx: Context, pi: PendingIntent?) {
        if (pi == null) return
        try {
            val opts = ActivityOptions.makeBasic().apply {
                if (Build.VERSION.SDK_INT >= 34) {
                    setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                }
            }.toBundle()
            pi.send(ctx, 0, null, null, null, null, opts)
        } catch (_: Exception) { }
    }

    fun answer(ctx: Context) {
        val c = current ?: return
        if (c.answered) return
        c.answered = true
        send(ctx, c.answer)
        changed()
        // Messenger sometimes picks the earpiece when the call connects, so try a few times.
        listOf(1000L, 3000L, 6000L).forEach { d -> handler.postDelayed({ forceSpeaker(ctx) }, d) }
        keepSpeaker(ctx)
    }

    private var keepToken = 0

    /**
     * Messenger only sets up the call audio when the other person picks up (it can ring for a while first),
     * and it can move the sound back to the earpiece. So keep checking: whenever a call is in progress and
     * the speaker is not the output, put it back. Stops a few seconds after the call's audio ends.
     */
    fun keepSpeaker(ctx: Context, waitForConnectMs: Long = 120_000L) {
        val token = ++keepToken
        val started = System.currentTimeMillis()
        var sawCall = false
        var quietSince = 0L
        val tick = object : Runnable {
            override fun run() {
                if (token != keepToken) return
                val am = try { ctx.getSystemService(AudioManager::class.java) } catch (_: Exception) { return }
                val now = System.currentTimeMillis()
                if (am.mode == AudioManager.MODE_IN_COMMUNICATION) {
                    sawCall = true; quietSince = 0L
                    val onSpeaker = if (Build.VERSION.SDK_INT >= 31) am.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                                    else @Suppress("DEPRECATION") am.isSpeakerphoneOn
                    if (!onSpeaker) { forceSpeaker(ctx); SignalLog.dbg(ctx, "CALL", "Messenger audio was not on speaker, switched it") }
                } else {
                    if (quietSince == 0L) quietSince = now
                    if (sawCall && now - quietSince > 6000L) return
                    if (!sawCall && now - started > waitForConnectMs) return
                }
                if (now - started > 2 * 3600_000L) return
                handler.postDelayed(this, 1500L)
            }
        }
        handler.postDelayed(tick, 1500L)
    }

    fun decline(ctx: Context) {
        val c = current ?: return
        send(ctx, c.decline)
    }

    fun forceSpeaker(ctx: Context) {
        try {
            val am = ctx.getSystemService(AudioManager::class.java)
            if (Build.VERSION.SDK_INT >= 31) {
                am.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let { am.setCommunicationDevice(it) }
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
        } catch (_: Exception) { }
    }
}
