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

    // ---- auto-answer-on-speaker contacts (stored as last 10 digits)
    private fun key(n: String) = n.filter { it.isDigit() }.takeLast(10)

    fun isAuto(c: Context, number: String?): Boolean {
        if (number.isNullOrBlank()) return false
        val k = key(number)
        if (k.length < 7) return false
        return sp(c).getStringSet("autoNums", emptySet())!!.contains(k)
    }

    fun setAuto(c: Context, number: String, on: Boolean) {
        val s = sp(c).getStringSet("autoNums", emptySet())!!.toMutableSet()
        if (on) s.add(key(number)) else s.remove(key(number))
        sp(c).edit().putStringSet("autoNums", s).apply()
    }

    /** Seconds the phone rings before an auto-answer contact is picked up. */
    fun autoDelay(c: Context) = sp(c).getInt("autoDelay", 5)
    fun setAutoDelay(c: Context, s: Int) = sp(c).edit().putInt("autoDelay", s).apply()

    // ---- Messenger calls: auto-answer by name
    fun autoNames(c: Context): List<String> =
        sp(c).getString("autoNames", "")!!.split("\n").filter { it.isNotBlank() }

    fun saveAutoNames(c: Context, l: List<String>) =
        sp(c).edit().putString("autoNames", l.joinToString("\n")).apply()

    fun isAutoName(c: Context, title: String?): Boolean {
        if (title.isNullOrBlank()) return false
        val words = title.lowercase().split(Regex("[^\\p{L}0-9]+")).filter { it.isNotEmpty() }
        return autoNames(c).any { n ->
            val name = n.trim()
            name.isNotEmpty() && (title.contains(name, ignoreCase = true) ||
                name.lowercase().split(Regex("[^\\p{L}0-9]+")).firstOrNull { it.length >= 3 }?.let { it in words } == true)
        }
    }

    /** Off by default: auto-answering a video call would switch her camera on. */
    fun autoVideo(c: Context) = sp(c).getBoolean("autoVideo", false)
    fun setAutoVideo(c: Context, v: Boolean) = sp(c).edit().putBoolean("autoVideo", v).apply()

    fun porcupineKey(c: Context) = sp(c).getString("porcupineKey", "") ?: ""
    fun setPorcupineKey(c: Context, v: String) = sp(c).edit().putString("porcupineKey", v.trim()).apply()
    fun porcupineSensitivity(c: Context) = sp(c).getFloat("porcupineSens", 0.6f)
    fun autoUpdate(c: Context) = sp(c).getBoolean("autoUpdate", true)
    fun setAutoUpdate(c: Context, v: Boolean) = sp(c).edit().putBoolean("autoUpdate", v).apply()
    fun lastAutoCheck(c: Context) = sp(c).getLong("lastAutoCheck", 0L)
    fun setLastAutoCheck(c: Context, t: Long) = sp(c).edit().putLong("lastAutoCheck", t).apply()
    fun lastUpdateCheck(c: Context) = sp(c).getLong("lastUpdateCheck", 0L)
    fun setLastUpdateCheck(c: Context, t: Long) = sp(c).edit().putLong("lastUpdateCheck", t).apply()

    // ---- Messenger name/ID per person (for voice "Messenger" calls)
    private fun mkey(n: String): String {
        val d = n.filter { it.isDigit() }.takeLast(10)
        return "mid_" + (if (d.isEmpty()) n.lowercase().trim() else d)
    }

    /** A person who is only on Facebook has no phone number; their "number" is fb:name. */
    fun isFb(number: String?) = number?.startsWith("fb:") == true

    /** The banking app on her phone (CIBC). */
    const val BANK_PKG = "com.cibc.android.mobi"
    fun messengerId(c: Context, number: String): String = sp(c).getString(mkey(number), "") ?: ""
    fun setMessengerId(c: Context, number: String, id: String) =
        sp(c).edit().putString(mkey(number), id.trim()).apply()

    /** Voice home screen starts listening by itself when opened. */
    fun voiceAuto(c: Context) = sp(c).getBoolean("voiceAuto", true)
    fun setVoiceAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("voiceAuto", v).apply()

    // ---- signal alarm, help contact
    fun signalAlarm(c: Context) = sp(c).getBoolean("signalAlarm", true)
    fun setSignalAlarm(c: Context, v: Boolean) = sp(c).edit().putBoolean("signalAlarm", v).apply()

    /** Help contact as name|number, or null. */
    fun help(c: Context): Pair<String, String>? {
        val s = sp(c).getString("help", "") ?: ""
        val i = s.indexOf('|')
        return if (i > 0 && i < s.length - 1) s.substring(0, i) to s.substring(i + 1) else null
    }
    fun setHelp(c: Context, h: Pair<String, String>?) =
        sp(c).edit().putString("help", if (h == null) "" else h.first + "|" + h.second).apply()

    /** How fast the app talks: 0.65 very slow, 0.8 slow, 1.0 normal. */
    fun speechRate(c: Context) = sp(c).getFloat("speechRate", 0.8f)
    fun setSpeechRate(c: Context, r: Float) = sp(c).edit().putFloat("speechRate", r).apply()

    // ---- apps page: ones hidden in Settings
    fun hiddenApps(c: Context): Set<String> = sp(c).getStringSet("hiddenApps", emptySet())!!.toSet()
    fun setHiddenApps(c: Context, s: Set<String>) = sp(c).edit().putStringSet("hiddenApps", s).apply()

    /** "Hey Ali" listening while she is in other apps (Facebook, Instagram…). Off until turned on in Settings. */
    fun everywhere(c: Context) = sp(c).getBoolean("everywhere", false)
    fun setEverywhere(c: Context, v: Boolean) = sp(c).edit().putBoolean("everywhere", v).apply()

    fun wake(c: Context) = sp(c).getBoolean("wake", true)
    fun setWake(c: Context, v: Boolean) = sp(c).edit().putBoolean("wake", v).apply()
}
