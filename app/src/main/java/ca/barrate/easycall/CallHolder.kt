package ca.barrate.easycall

import android.telecom.Call

/** Shared state between the call service and the screens. */
object CallHolder {
    var call: Call? = null
    var service: CallService? = null
    private val listeners = mutableListOf<() -> Unit>()

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() { listeners.toList().forEach { it() } }
}
