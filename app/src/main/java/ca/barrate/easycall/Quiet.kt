package ca.barrate.easycall

import android.content.Context
import android.media.AudioManager

/** Silences the phone's own "listening" dings while we listen. Always turned back on afterwards. */
object Quiet {
    private var on = false

    fun set(ctx: Context, mute: Boolean) {
        if (on == mute) return
        on = mute
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        for (st in listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)) {
            try { am.adjustStreamVolume(st, if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) { }
        }
    }
}
