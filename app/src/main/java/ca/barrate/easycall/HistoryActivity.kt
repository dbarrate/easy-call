package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.telecom.TelecomManager
import android.text.format.DateUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Recent calls on their own screen. Tap a row to call that number back. */
class HistoryActivity : Activity() {

    private lateinit var content: LinearLayout
    private var talker: Talker? = null
    private var heyAli: HeyAli? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.activityStyle(this))
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        heyAli = HeyAli(this, talker!!, null, "Home, Phone, Text messages, or Social media")
    }

    override fun onResume() {
        super.onResume()
        build()
        SignalLog.dbg(this, "SCREEN", "History opened")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) heyAli?.start()
    }

    override fun onPause() { heyAli?.stop(); talker?.stop(); super.onPause() }

    override fun onDestroy() { talker?.shutdown(); super.onDestroy() }

    private fun build() {
        content.removeAllViews()
        content.addView(softButton("←  Back", 26f, 80).apply { setOnClickListener { finish() } })
        content.addView(label("Recent calls", 32f, Colors.ink, bold = true).apply { setPadding(0, dp(8), 0, dp(2)) })
        heyAli?.let { content.addView(it.makeLine()) }
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            content.addView(label("Allow call history in the main screen setup first.", 20f, Colors.grey))
            return
        }
        val args = Bundle().apply {
            putInt(ContentResolver.QUERY_ARG_LIMIT, 40)
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(CallLog.Calls.DATE))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
        }
        var count = 0
        try {
            contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.CACHED_NAME),
                args, null
            )?.use { c ->
                while (c.moveToNext()) {
                    count++
                    val number = c.getString(0) ?: ""
                    val type = c.getInt(1)
                    val whenText = DateUtils.getRelativeTimeSpanString(
                        c.getLong(2), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                        DateUtils.FORMAT_ABBREV_RELATIVE
                    ).toString() + "  ·  " + DateUtils.formatDateTime(
                        this, c.getLong(2),
                        DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
                    )
                    val name = Prefs.nameFor(this, number) ?: c.getString(3)?.takeIf { it.isNotBlank() }
                        ?: number.ifBlank { "Unknown caller" }
                    val (arrow, what, color) = when (type) {
                        CallLog.Calls.MISSED_TYPE -> Triple("✖", "Missed", Colors.red)
                        CallLog.Calls.REJECTED_TYPE -> Triple("✖", "Declined", Colors.red)
                        CallLog.Calls.OUTGOING_TYPE -> Triple("↗", "Called", Colors.grey)
                        CallLog.Calls.BLOCKED_TYPE -> Triple("✖", "Blocked", Colors.red)
                        else -> Triple("↙", "Received", Colors.grey)
                    }
                    content.addView((if (color == Colors.red) bigButton("$arrow  $name\n$what · $whenText", color, 20f, 84) else softButton("$arrow  $name\n$what · $whenText", 20f, 84)).apply {
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        setPadding(dp(20), 0, dp(12), 0)
                        if (number.isNotBlank()) setOnClickListener { confirmCall("Call $name?") { call(number) } }
                    })
                }
            }
        } catch (_: Exception) { }
        if (count == 0) content.addView(label("No calls yet", 20f, Colors.grey))
    }

    private fun call(number: String) {
        try {
            getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), Bundle())
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't place the call", Toast.LENGTH_LONG).show()
        }
    }
}
