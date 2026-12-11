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
}
