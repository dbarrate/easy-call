package ca.barrate.easycall

import android.content.Context

/** Tiny settings + favourites store. */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("easycall", Context.MODE_PRIVATE)

    fun voice(c: Context) = sp(c).getBoolean("voice", true)
    fun setVoice(c: Context, v: Boolean) = sp(c).edit().putBoolean("voice", v).apply()

    fun speaker(c: Context) = sp(c).getBoolean("speaker", true)
    fun setSpeaker(c: Context, v: Boolean) = sp(c).edit().putBoolean("speaker", v).apply()

    fun favorites(c: Context): List<Pair<String, String>> =
        sp(c).getString("favs", "")!!
            .split("\n")
            .filter { it.contains("|") }
            .map { line ->
                val i = line.indexOf('|')
                line.substring(0, i) to line.substring(i + 1)
            }

    fun saveFavorites(c: Context, list: List<Pair<String, String>>) {
        val text = list.joinToString("\n") { (n, p) ->
            n.replace("|", " ").replace("\n", " ") + "|" + p.replace("\n", "")
        }
        sp(c).edit().putString("favs", text).apply()
    }

    /** Name for a number if it is one of the saved favourites. */
    fun nameFor(c: Context, number: String?): String? {
        if (number.isNullOrBlank()) return null
        val digits = number.filter { it.isDigit() }.takeLast(10)
        if (digits.isEmpty()) return null
        return favorites(c).firstOrNull { it.second.filter { ch -> ch.isDigit() }.takeLast(10) == digits }?.first
    }

    // ---- door buzzer: these numbers are auto-answered and get a keypad digit pressed
    fun buzzEnabled(c: Context) = sp(c).getBoolean("buzzOn", true)
    fun setBuzzEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("buzzOn", v).apply()

    fun buzzDigit(c: Context): String = sp(c).getString("buzzDigit", "9") ?: "9"
    fun setBuzzDigit(c: Context, d: String) = sp(c).edit().putString("buzzDigit", d).apply()

    fun buzzNumbers(c: Context): List<String> =
        sp(c).getString("buzzNums", "")!!.split("\n").filter { it.isNotBlank() }

    fun saveBuzzNumbers(c: Context, l: List<String>) =
        sp(c).edit().putString("buzzNums", l.joinToString("\n")).apply()

    fun isBuzzer(c: Context, number: String?): Boolean {
        if (!buzzEnabled(c) || number.isNullOrBlank()) return false
        val d = number.filter { it.isDigit() }.takeLast(10)
        if (d.length < 7) return false
        return buzzNumbers(c).any { it.filter { ch -> ch.isDigit() }.takeLast(10) == d }
    }
}
