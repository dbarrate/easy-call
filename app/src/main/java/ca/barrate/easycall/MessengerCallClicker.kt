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
        if (seen.size >= 60 || depth > 30) return
        val d = node.contentDescription?.toString()?.trim()
        val t = node.text?.toString()?.trim()
        val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
        if (!d.isNullOrEmpty() && d.length <= 40) seen.add("[" + (if (node.isClickable) "tap " else "") + cls + "] desc=" + d)
        else if (!t.isNullOrEmpty() && t.length <= 40) seen.add("[" + (if (node.isClickable) "tap " else "") + cls + "] text=" + t)
        else if (node.isClickable && cls.isNotEmpty()) seen.add("[tap $cls] (no label)")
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
                    collect(rootInActiveWindow ?: return@postDelayed)
                    MessengerLauncher.pending = null
                    MessengerLauncher.saveReport(applicationContext,
                        "Looked at Messenger ${event.packageName} for 12s, no call button. Saw:\n" + seen.joinToString("\n").ifEmpty { "(nothing)" })
                    android.widget.Toast.makeText(
                        applicationContext,
                        "Couldn't find Messenger's call button. Open Setup to see what I saw.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }, 12000)
        }
        val roots = mutableListOf(root)
        try { windows?.forEach { w -> w.root?.let { r -> if (r.packageName?.toString() in MessengerCallListener.PACKAGES) roots.add(r) } } } catch (_: Exception) { }
        roots.forEach { collect(it) }
        if (seen.isEmpty()) seen.add("(root ${root.className}, ${root.childCount} children, ${roots.size} windows)")
        var node: AccessibilityNodeInfo? = null
        for (r in roots) { node = find(r, if (p.video) videoRx else voiceRx); if (node != null) break }
        if (node == null) return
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
