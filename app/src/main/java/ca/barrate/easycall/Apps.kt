package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri

/** The apps on her Apps page: a ready list, plus anything else she installs, minus what is hidden in Settings. */
object Apps {
    const val FACTOR = "com.factor75.factor75"

    class Entry(val label: String, val pkg: String, val intent: Intent?, val missing: Boolean = false)

    private class Known(val label: String, val pkgs: List<String>, val always: Boolean = false)

    // Factor comes first and always shows, so she can install it from here if it is missing.
    private val known = listOf(
        Known("Factor", listOf(FACTOR), always = true),
        Known("Facebook", listOf("com.facebook.katana", "com.facebook.lite")),
        Known("Instagram", listOf("com.instagram.android")),
        Known("YouTube", listOf("com.google.android.youtube")),
        Known("Email", listOf("com.microsoft.office.outlook", "com.google.android.gm", "com.google.android.gm.lite")),
        Known("Banking", listOf(Prefs.BANK_PKG)),
        Known("Chrome", listOf("com.android.chrome")),
        Known("Maps", listOf("com.google.android.apps.maps")),
        Known("Photos", listOf("com.google.android.apps.photos")),
        Known("Weather", listOf("com.google.android.apps.weather")),
        Known("Calendar", listOf("com.google.android.calendar")),
    )

    private val skip = setOf("com.facebook.orca", "com.facebook.mlite")

    /** Everything that could be on the page, ignoring what is hidden. */
    fun candidates(c: Context): List<Entry> {
        val pm = c.packageManager
        val out = ArrayList<Entry>()
        val used = HashSet<String>()
        for (k in known) {
            val pkg = k.pkgs.firstOrNull { pm.getLaunchIntentForPackage(it) != null }
            if (pkg != null) {
                out.add(Entry(k.label, pkg, pm.getLaunchIntentForPackage(pkg)))
                used.addAll(k.pkgs)
            } else if (k.always) {
                out.add(Entry(k.label, k.pkgs[0], playLink(k.pkgs[0]), missing = true))
                used.addAll(k.pkgs)
            }
        }
        try {
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val more = pm.queryIntentActivities(main, 0)
                .map { it.activityInfo.applicationInfo to it }
                .filter { (ai, _) -> ai.packageName != c.packageName && ai.packageName !in used && ai.packageName !in skip && (ai.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .distinctBy { it.first.packageName }
                .map { (ai, ri) -> Entry(ri.loadLabel(pm).toString(), ai.packageName, pm.getLaunchIntentForPackage(ai.packageName)) }
                .filter { it.intent != null }
                .sortedBy { it.label.lowercase() }
            out.addAll(more)
        } catch (_: Exception) { }
        return out
    }

    fun shown(c: Context): List<Entry> {
        val hidden = Prefs.hiddenApps(c)
        return candidates(c).filter { it.pkg !in hidden || it.pkg == FACTOR }.also { Nav.registerApps(it) }
    }

    fun playLink(pkg: String) = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))

    fun open(c: Context, e: Entry) {
        val i = e.intent ?: return
        try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) {
            try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${e.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }
    }
}
