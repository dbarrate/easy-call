package ca.barrate.easycall

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import java.util.WeakHashMap

/** The looks she can pick in Settings. All are dark, so text stays easy to read. */
object Themes {
    class P(
        val id: String, val label: String, bg: String, bgListening: String, card: String, line: String,
        go: String, stop: String, extra: String, grey: String, ink: String,
    ) {
        val bg = Color.parseColor(bg); val bgListening = Color.parseColor(bgListening)
        val card = Color.parseColor(card); val line = Color.parseColor(line)
        val go = Color.parseColor(go); val stop = Color.parseColor(stop); val extra = Color.parseColor(extra)
        val grey = Color.parseColor(grey); val ink = Color.parseColor(ink)
    }

    val all = listOf(
        P("plum", "Plum and gold", "#2A1730", "#4B1D2F", "#3A2342", "#5A3F63", "#D9B26F", "#D9607A", "#B98FC4", "#B9A3BD", "#F6EBD9"),
        P("midnight", "Midnight blue", "#0F1B2D", "#2D1F3A", "#182A44", "#2E4468", "#8EC5FF", "#F0788A", "#A9B8FF", "#9FB0C8", "#EAF2FF"),
        P("forest", "Forest green", "#14261C", "#2B2A1A", "#1F3A2A", "#38604A", "#A8D8A0", "#E07A6A", "#D9C98B", "#A9BFAE", "#F2EFDF"),
        P("rose", "Dusty rose", "#2B1620", "#4A1A2A", "#40222F", "#62394A", "#F2A6B8", "#E5546C", "#D9B8F0", "#C4A4B0", "#FFF0F3"),
        P("contrast", "High contrast", "#000000", "#2A0000", "#1A1A1A", "#FFD400", "#FFD400", "#FF5A5A", "#7CE0FF", "#CFCFCF", "#FFFFFF")
    )

    @Volatile var cur: P = all[0]
    private var stamp = 0
    private val seen = WeakHashMap<Activity, Int>()

    fun load(c: Context) {
        val id = c.getSharedPreferences("easycall", Context.MODE_PRIVATE).getString("theme", "plum")
        cur = all.firstOrNull { it.id == id } ?: all[0]
    }

    fun set(c: Context, id: String) {
        c.getSharedPreferences("easycall", Context.MODE_PRIVATE).edit().putString("theme", id).apply()
        load(c)
        stamp++
    }

    private fun res(c: Context, kind: String, base: String) =
        c.resources.getIdentifier(base + "_" + cur.id, kind, c.packageName)

    fun activityStyle(c: Context) = res(c, "style", "AliTheme")
    fun dialogStyle(c: Context) = res(c, "style", "AliDialog")

    /** Redraws every open screen when the look changes. */
    fun install(app: Application) {
        load(app)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) { seen[a] = stamp }
            override fun onActivityResumed(a: Activity) {
                if (a is InCallActivity || a is ExternalCallActivity) return
                if ((seen[a] ?: stamp) != stamp) { seen[a] = stamp; a.recreate() }
            }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) { seen.remove(a) }
        })
    }
}

class App : Application() {
    companion object { @Volatile var visible = 0 }

    override fun onCreate() {
        super.onCreate()
        SignalLog.dbg(this, "APP", "process started")
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            SignalLog.dbg(this, "CRASH", "${e.javaClass.simpleName}: ${e.message} at ${e.stackTrace.take(4).joinToString(" < ")}")
            old?.uncaughtException(t, e)
        }
        Themes.install(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: android.app.Activity) { visible++ }
            override fun onActivityStopped(a: android.app.Activity) { visible = maxOf(0, visible - 1) }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }
}
