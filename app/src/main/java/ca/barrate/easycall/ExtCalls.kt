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
