package ca.barrate.easycall

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Only active for a few seconds after she asks for a Messenger call: looks for Messenger's
 * voice-call or video-call button in the open chat and presses it. Ignores everything else.
 */
class MessengerCallClicker : AccessibilityService() {

    private val voiceRx = Regex("(?i)^(start (a )?|make (a )?)?(voice |audio )?call$")
    private val videoRx = Regex("(?i)^(start (a )?|make (a )?)?video (call|chat)$")

    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private var watching: MessengerLauncher.Pending? = null
    private val seen = linkedSetOf<String>()

    private fun collect(node: AccessibilityNodeInfo, depth: Int = 0) {
        if (seen.size >= 14 || depth > 25) return
        val d = node.contentDescription?.toString()?.trim()
        if (!d.isNullOrEmpty() && d.length <= 30 && node.isClickable) seen.add(d)
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, depth + 1) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val p = MessengerLauncher.pending ?: return
        if (System.currentTimeMillis() > p.expires) { MessengerLauncher.pending = null; return }
        if (event.packageName?.toString() !in MessengerCallListener.PACKAGES) return
        val root = rootInActiveWindow ?: return
        if (watching !== p) {
            watching = p
            seen.clear()
            ui.postDelayed({
                if (MessengerLauncher.pending === p) {
                    MessengerLauncher.pending = null
                    android.widget.Toast.makeText(
                        applicationContext,
                        "Couldn't find Messenger's call button. Buttons seen: " + seen.joinToString(", ").ifEmpty { "none" },
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }, 12000)
        }
        collect(root)
        val node = find(root, if (p.video) videoRx else voiceRx) ?: return
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            MessengerLauncher.pending = null
            listOf(2000L, 4000L, 7000L).forEach { d ->
                android.os.Handler(mainLooper).postDelayed({ ExtCalls.forceSpeaker(applicationContext) }, d)
            }
        }
    }

    private fun find(node: AccessibilityNodeInfo, rx: Regex): AccessibilityNodeInfo? {
        val cd = node.contentDescription?.toString()?.trim()
        val loose = cd != null && cd.length <= 30 && node.isClickable &&
            if (rx === videoRx) cd.contains("video", true)
            else cd.contains("call", true) && !cd.contains("video", true) && !cd.contains("end", true)
        if (cd != null && cd.length <= 30 && (rx.matches(cd) || loose)) return node
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            find(c, rx)?.let { return it }
        }
        return null
    }

    override fun onInterrupt() {}
}
