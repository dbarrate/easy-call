package ca.barrate.easycall

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import ai.picovoice.porcupine.Porcupine
import java.io.File

/**
 * "Hey Ali" detected by Picovoice Porcupine, an engine built only to spot one phrase. Needs her Picovoice key
 * (typed in Settings) and the trained phrase file bundled as assets/hey_ali.ppn. If anything is missing or fails to
 * start, the caller falls back to the Vosk wake detector.
 */
class PorcupineWake(private val ctx: Context, private val onFail: () -> Unit, private val onWake: () -> Unit) {
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread { run() }.also { it.name = "porcupine"; it.start() }
    }

    fun stop() {
        running = false
        val t = thread
        thread = null
        try { if (t != null && t !== Thread.currentThread()) t.join(1500) } catch (_: Exception) { }
    }

    private fun run() {
        var porcupine: Porcupine? = null
        var rec: AudioRecord? = null
        try {
            val ppn = File(ctx.filesDir, "hey_ali.ppn")
            ctx.assets.open(ASSET).use { i -> ppn.outputStream().use { o -> i.copyTo(o) } }
            porcupine = Porcupine.Builder()
                .setAccessKey(Prefs.porcupineKey(ctx).trim())
                .setKeywordPath(ppn.absolutePath)
                .setSensitivity(Prefs.porcupineSensitivity(ctx))
                .build(ctx)
            val frame = porcupine.frameLength
            val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, frame * 2 * 4))
            if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("microphone not available")
            rec.startRecording()
            SignalLog.dbg(ctx, "PORCUPINE", "listening for Hey Ali (v${porcupine.version})")
            val buf = ShortArray(frame)
            while (running) {
                var got = 0
                while (running && got < frame) {
                    val n = rec.read(buf, got, frame - got)
                    if (n < 0) throw IllegalStateException("microphone read error $n")
                    got += n
                }
                if (!running) break
                if (porcupine.process(buf) >= 0) {
                    SignalLog.dbg(ctx, "PORCUPINE", "heard Hey Ali")
                    running = false
                    try { rec.stop() } catch (_: Exception) { }
                    onWake()
                    break
                }
            }
        } catch (e: Throwable) {
            if (running) {
                running = false
                SignalLog.dbg(ctx, "PORCUPINE", "couldn't run (${e.javaClass.simpleName}: ${e.message}), using the other voice engine")
                onFail()
            }
        } finally {
            try { rec?.stop() } catch (_: Exception) { }
            try { rec?.release() } catch (_: Exception) { }
            try { porcupine?.delete() } catch (_: Exception) { }
        }
    }

    companion object {
        private const val ASSET = "hey_ali.ppn"

        fun hasPhraseFile(ctx: Context) = try { ctx.assets.list("")?.contains(ASSET) == true } catch (_: Exception) { false }

        /** True when she has a key and the trained phrase file is in the app. */
        fun ready(ctx: Context) = Prefs.porcupineKey(ctx).isNotBlank() && hasPhraseFile(ctx)
    }
}
