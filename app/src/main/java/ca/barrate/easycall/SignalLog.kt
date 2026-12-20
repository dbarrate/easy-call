package ca.barrate.easycall

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A plain text log of signal changes and call events, so missed calls can be matched to what the phone was reporting. */
object SignalLog {
    @Volatile var lastSnapshot = ""
    private const val MAX_LINES = 1200
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    private fun file(c: Context) = File(c.applicationContext.filesDir, "signal.log")

    @Synchronized
    fun add(c: Context, text: String) {
        try {
            val f = file(c)
            f.appendText(fmt.format(Date()) + "  " + text + "\n")
            if (f.length() > 150_000) {
                f.writeText(f.readLines().takeLast(MAX_LINES).joinToString("\n") + "\n")
            }
        } catch (_: Exception) { }
    }

    /** What the app is doing (voice, screens, wake word), so problems can be traced afterwards. */
    fun dbg(c: Context, tag: String, text: String) = add(c, "$tag: $text")

    /** A call event, stamped with what the phone was reporting at that moment. */
    fun call(c: Context, text: String) = add(c, "CALL: $text   [$lastSnapshot]")

    @Synchronized
    fun read(c: Context, lines: Int = 80): String =
        try {
            file(c).readLines()
                .filter { !it.contains(" bars: ") && !it.contains("service started") && !it.contains("busy=") }
                .takeLast(lines).joinToString("\n")
        } catch (_: Exception) { "" }

    @Synchronized
    fun clear(c: Context) { try { file(c).delete() } catch (_: Exception) { } }
}
