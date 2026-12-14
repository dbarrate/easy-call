package ca.barrate.easycall

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/** The one sound the app makes when it hears "Hey Ali". */
object Ding {
    fun play() {
        try {
            val t = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            t.startTone(ToneGenerator.TONE_PROP_BEEP2, 220)
            Handler(Looper.getMainLooper()).postDelayed({ t.release() }, 600)
        } catch (_: Exception) { }
    }
    const val WAIT_MS = 450L
}
