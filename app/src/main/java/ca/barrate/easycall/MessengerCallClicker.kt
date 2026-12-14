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
                        "Gave up at step ${p.stage} (0=search, 1=pick ${p.name ?: "chat"}, 2=call button). Saw:\n" + seen.joinToString("\n").ifEmpty { "(nothing)" })
                    android.widget.Toast.makeText(
                        applicationContext,
                        "Couldn't find Messenger's call button. Open Setup to see what I saw.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    MessengerLauncher.fallbackCall(applicationContext, p.fallback)
                }
            }, if (p.message != null) 22000L else if (p.name != null) 28000L else 12000L)
        }
        val roots = mutableListOf(root)
        try { windows?.forEach { w -> w.root?.let { r -> if (r.packageName?.toString() in MessengerCallListener.PACKAGES) roots.add(r) } } } catch (_: Exception) { }
        roots.forEach { collect(it) }
        if (seen.isEmpty()) seen.add("(root ${root.className}, ${root.childCount} children, ${roots.size} windows)")
        if (p.name != null && p.stage < 2) { searchStep(p, roots); return }
        if (p.message != null) { messageStep(p, roots); return }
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
            ExtCalls.keepSpeaker(applicationContext)
        }
    }

    private fun label(n: AccessibilityNodeInfo): String =
        (n.text?.toString() ?: n.contentDescription?.toString() ?: "").trim()

    private fun findNode(node: AccessibilityNodeInfo, depth: Int = 0, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (depth > 30) return null
        if (pred(node)) return node
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            findNode(c, depth + 1, pred)?.let { return it }
        }
        return null
    }

    private fun tap(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        while (x != null && !x.isClickable) x = x.parent
        return (x ?: n).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /** Sending a Messenger text: type it into the message box, then press Send. */
    private fun messageStep(p: MessengerLauncher.Pending, roots: List<AccessibilityNodeInfo>) {
        val msg = p.message ?: return
        if (p.stage < 3) {
            for (r in roots) {
                val edit = findNode(r) { it.isEditable || it.className?.toString()?.contains("EditText") == true }
                if (edit != null) {
                    edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, msg) }
                    if (edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) p.stage = 3
                    return
                }
            }
        } else {
            val sendRx = Regex("(?i)^send( message)?$")
            for (r in roots) {
                val btn = findNode(r) { sendRx.matches(label(it)) && it.isClickable || (it.contentDescription?.toString()?.let { d -> sendRx.matches(d.trim()) } == true) }
                if (btn != null && tap(btn)) {
                    MessengerLauncher.pending = null
                    MessengerLauncher.saveReport(applicationContext, "Messenger text: typed the message and pressed Send.")
                    return
                }
            }
        }
    }

    /** Steps 0 and 1 when she only has a name: type it into Messenger's search, then open the matching chat. */
    private fun searchStep(p: MessengerLauncher.Pending, roots: List<AccessibilityNodeInfo>) {
        val name = p.name ?: return
        if (p.stage == 0) {
            for (r in roots) {
                val edit = findNode(r) { it.isEditable || it.className?.toString()?.contains("EditText") == true }
                if (edit != null) {
                    edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val args = android.os.Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name)
                    }
                    if (edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) p.stage = 1
                    return
                }
            }
            for (r in roots) {
                val btn = findNode(r) { label(it).contains("search", true) && label(it).length <= 40 }
                if (btn != null && tap(btn)) return
            }
        } else if (p.stage == 1) {
            for (r in roots) {
                val row = findNode(r) { !it.isEditable && label(it).contains(name, true) }
                if (row != null && tap(row)) { p.stage = 2; return }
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

    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { if (instance === this) instance = null; return super.onUnbind(intent) }

    companion object {
        @Volatile var instance: MessengerCallClicker? = null

        /** Opens the phone's own power menu (Power off / Restart). Returns false if the helper isn't on. */
        fun goHome(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_HOME) ?: false

        fun openPowerMenu(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) ?: false
    }
}
