package ca.barrate.easycall

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** The small English voice model Vosk needs. Downloaded once from Setup, then works with no internet. */
object VoskModel {
    private const val URL_ZIP = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"

    @Volatile var downloading = false
    @Volatile var status = ""

    private fun root(c: Context) = File(c.filesDir, "vosk")

    fun dir(c: Context): File? =
        root(c).listFiles()?.firstOrNull { it.isDirectory && File(it, "am").exists() }

    fun ready(c: Context) = dir(c) != null

    /** onProgress and onDone are called from a background thread. onDone gets an error text or null. */
    fun download(c: Context, onProgress: () -> Unit, onDone: (String?) -> Unit) {
        if (downloading) return
        downloading = true
        status = "Starting…"
        val app = c.applicationContext
        Thread {
            var err: String? = null
            val tmp = File(app.filesDir, "vosk-tmp")
            try {
                tmp.deleteRecursively()
                tmp.mkdirs()
                val conn = URL(URL_ZIP).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                val total = conn.contentLengthLong
                var read = 0L
                var lastTick = 0L
                val canon = tmp.canonicalPath + File.separator
                ZipInputStream(conn.inputStream.buffered()).use { zin ->
                    var e = zin.nextEntry
                    val buf = ByteArray(64 * 1024)
                    while (e != null) {
                        val out = File(tmp, e.name)
                        if (!out.canonicalPath.startsWith(canon)) throw Exception("Bad file in download")
                        if (e.isDirectory) out.mkdirs()
                        else {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { o ->
                                while (true) {
                                    val n = zin.read(buf)
                                    if (n < 0) break
                                    o.write(buf, 0, n)
                                    read += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastTick > 700) {
                                        lastTick = now
                                        status = if (total > 0) "Downloading… ${(read * 100 / total).coerceAtMost(99)}%" else "Downloading…"
                                        onProgress()
                                    }
                                }
                            }
                        }
                        e = zin.nextEntry
                    }
                }
                root(app).deleteRecursively()
                if (!tmp.renameTo(root(app))) throw Exception("Couldn't save the voice files")
                if (!ready(app)) throw Exception("The download was incomplete")
                status = "Ready"
            } catch (ex: Exception) {
                err = ex.message ?: ex.javaClass.simpleName
                status = "Failed: $err"
                tmp.deleteRecursively()
            }
            downloading = false
            onDone(err)
        }.start()
    }
}
