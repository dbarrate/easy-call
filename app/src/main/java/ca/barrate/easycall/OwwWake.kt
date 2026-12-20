package ca.barrate.easycall

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.nio.FloatBuffer

/**
 * "Hey Marigold" detected by a trained openWakeWord model (runs on the phone, no internet, no key).
 * Pipeline per 80 ms of sound: mel spectrogram -> speech embedding -> small classifier over the last 16 embeddings.
 * If anything fails to load or run, the caller falls back to the Vosk detector.
 */
class OwwWake(private val ctx: Context, private val onFail: () -> Unit, private val onWake: () -> Unit) {
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread { run() }.also { it.name = "oww"; it.start() }
    }

    fun stop() {
        running = false
        val t = thread
        thread = null
        try { if (t != null && t !== Thread.currentThread()) t.join(1500) } catch (_: Exception) { }
    }

    private fun load(env: OrtEnvironment, name: String): OrtSession {
        val bytes = ctx.assets.open(name).use { it.readBytes() }
        val o = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1); setInterOpNumThreads(1) }
        return env.createSession(bytes, o)
    }

    private fun flat(t: OnnxTensor): FloatArray { val b = t.floatBuffer; val a = FloatArray(b.remaining()); b.get(a); return a }

    private fun run() {
        var rec: AudioRecord? = null
        var env: OrtEnvironment? = null
        var mel: OrtSession? = null
        var emb: OrtSession? = null
        var clf: OrtSession? = null
        SignalLog.dbg(ctx, "OWW", "starting")
        try {
            env = OrtEnvironment.getEnvironment()
            mel = load(env, "melspectrogram.onnx")
            emb = load(env, "embedding_model.onnx")
            clf = load(env, "hey_marigold.onnx")
            val melIn = mel.inputNames.first(); val embIn = emb.inputNames.first(); val clfIn = clf.inputNames.first()

            val chunk = 1280
            val minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, chunk * 2 * 4))
            if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("microphone not available")
            rec.startRecording()
            val thr = Prefs.wakeThreshold(ctx)
            SignalLog.dbg(ctx, "OWW", "listening for Hey Marigold (trigger score ${"%.2f".format(thr)})")

            val raw = FloatArray(chunk + 480)          // last 110 ms + new 80 ms
            val melBuf = Array(76) { FloatArray(32) { 1f } }
            val feats = Array(16) { FloatArray(96) }
            val pcm = ShortArray(chunk)
            var chunks = 0
            var peak = 0f
            var lastPeakLog = 0L
            var hits = 0
            while (running) {
                var got = 0
                while (running && got < chunk) {
                    val n = rec.read(pcm, got, chunk - got)
                    if (n < 0) throw IllegalStateException("microphone read error $n")
                    got += n
                }
                if (!running) break
                System.arraycopy(raw, chunk, raw, 0, 480)
                for (i in 0 until chunk) raw[480 + i] = pcm[i].toFloat()

                // 1. mel spectrogram of the last 1760 samples -> 8 new frames
                val newFrames = OnnxTensor.createTensor(env, FloatBuffer.wrap(raw), longArrayOf(1, raw.size.toLong())).use { t ->
                    mel.run(mapOf(melIn to t)).use { r -> flat(r[0] as OnnxTensor) }
                }
                val nf = newFrames.size / 32
                if (nf > 0) {
                    val keep = 76 - nf
                    if (keep > 0) for (i in 0 until keep) melBuf[i] = melBuf[i + nf]
                    for (f in 0 until minOf(nf, 76)) {
                        val row = FloatArray(32) { newFrames[(nf - minOf(nf, 76) + f) * 32 + it] / 10f + 2f }
                        melBuf[76 - minOf(nf, 76) + f] = row
                    }
                }
                // 2. embedding of the last 76 mel frames
                val flatMel = FloatArray(76 * 32)
                for (i in 0 until 76) System.arraycopy(melBuf[i], 0, flatMel, i * 32, 32)
                val e = OnnxTensor.createTensor(env, FloatBuffer.wrap(flatMel), longArrayOf(1, 76, 32, 1)).use { t ->
                    emb.run(mapOf(embIn to t)).use { r -> flat(r[0] as OnnxTensor) }
                }
                for (i in 0 until 15) feats[i] = feats[i + 1]
                feats[15] = e.copyOf(96)
                // 3. classifier over the last 16 embeddings
                val flatF = FloatArray(16 * 96)
                for (i in 0 until 16) System.arraycopy(feats[i], 0, flatF, i * 96, 96)
                val score = OnnxTensor.createTensor(env, FloatBuffer.wrap(flatF), longArrayOf(1, 16, 96)).use { t ->
                    clf.run(mapOf(clfIn to t)).use { r -> flat(r[0] as OnnxTensor)[0] }
                }
                chunks++
                if (chunks < 20) continue // let the buffers fill with real sound first (about 1.5 s)
                if (score > peak) peak = score
                val now = System.currentTimeMillis()
                if (peak >= 0.10f && now - lastPeakLog > 3000) { lastPeakLog = now; SignalLog.dbg(ctx, "OWW", "heard something close, score ${"%.2f".format(peak)}"); peak = 0f }
                else if (now - lastPeakLog > 3000) peak = 0f
                hits = if (score >= thr) hits + 1 else 0
                if (hits >= 1) {
                    SignalLog.dbg(ctx, "OWW", "heard Hey Marigold, score ${"%.2f".format(score)}")
                    running = false
                    try { rec.stop() } catch (_: Exception) { }
                    onWake()
                    break
                }
            }
        } catch (t: Throwable) {
            if (running) {
                running = false
                SignalLog.dbg(ctx, "OWW", "couldn't run (${t.javaClass.simpleName}: ${t.message}), using the other voice engine")
                onFail()
            }
        } finally {
            try { rec?.stop() } catch (_: Exception) { }
            try { rec?.release() } catch (_: Exception) { }
            try { clf?.close(); emb?.close(); mel?.close() } catch (_: Exception) { }
        }
    }

    companion object {
        fun available(ctx: Context) = try { ctx.assets.list("")?.contains("hey_marigold.onnx") == true } catch (_: Exception) { false }
    }
}
