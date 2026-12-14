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

    /** For when another app is on screen: a tone played as an accessibility sound, plus a short buzz, so it is noticed even if media is quiet. */
    fun playLoud(ctx: android.content.Context) {
        try {
            val rate = 22050
            val n = rate * 3 / 10
            val pcm = ShortArray(n) { i ->
                val fade = minOf(1.0, minOf(i, n - i) / 800.0)
                (Math.sin(2 * Math.PI * 880.0 * i / rate) * 30000 * fade).toInt().toShort()
            }
            val t = android.media.AudioTrack.Builder()
                .setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(n * 2).setTransferMode(android.media.AudioTrack.MODE_STATIC).build()
            t.write(pcm, 0, n)
            t.play()
            Handler(Looper.getMainLooper()).postDelayed({ try { t.release() } catch (_: Exception) { } }, 700)
            SignalLog.dbg(ctx, "HEYALI", "ding played")
        } catch (e: Exception) {
            SignalLog.dbg(ctx, "HEYALI", "ding failed: ${e.javaClass.simpleName} ${e.message}")
            play()
        }
        try {
            val v = ctx.getSystemService(android.os.Vibrator::class.java)
            v?.vibrate(android.os.VibrationEffect.createOneShot(120, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) { }
    }
}
