package ca.barrate.easycall

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Looks for a newer build on GitHub and installs it. */
object Updater {
    private const val API = "https://api.github.com/repos/dbarrate/easy-call/releases/latest"

    class Info(val code: Long, val tag: String, val url: String)

    fun installedCode(ctx: Context): Long =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    /** Calls done(newerBuildOrNull, errorTextOrNull) on the main thread. */
    fun check(ctx: Context, done: (Info?, String?) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            var info: Info? = null
            var err: String? = null
            try {
                val c = URL(API).openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.connectTimeout = 10000
                c.readTimeout = 10000
                if (c.responseCode != 200) {
                    err = "Couldn't check right now (code ${c.responseCode})"
                } else {
                    val j = JSONObject(c.inputStream.bufferedReader().readText())
                    val tag = j.getString("tag_name")
                    val code = tag.trimStart('v').toLong()
                    val assets = j.getJSONArray("assets")
                    var url: String? = null
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url")
                    }
                    if (url != null && code > installedCode(app)) info = Info(code, tag, url)
                }
            } catch (e: Exception) {
                err = "No internet connection"
            }
            Handler(Looper.getMainLooper()).post { done(info, err) }
        }.start()
    }

    /** True if we may install; otherwise opens the settings page that allows it. */
    fun allowedToInstall(ctx: Context): Boolean {
        if (ctx.packageManager.canRequestPackageInstalls()) return true
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return false
    }

    /** Downloads the APK and hands it to Android's installer (one confirm tap). */
    fun install(ctx: Context, info: Info, quiet: Boolean = false, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            var err: String? = null
            try {
                val c = URL(info.url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (quiet && android.os.Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = installer.createSession(params)
                installer.openSession(id).use { s ->
                    s.openWrite("EasyCall.apk", 0, -1).use { out ->
                        c.inputStream.use { it.copyTo(out) }
                        s.fsync(out)
                    }
                    val pending = PendingIntent.getBroadcast(
                        app, id, Intent(app, InstallResultReceiver::class.java).putExtra("quiet", quiet),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )
                    s.commit(pending.intentSender)
                }
            } catch (e: Exception) {
                err = "Download failed. Check the internet and try again."
            }
            Handler(Looper.getMainLooper()).post { done(err) }
        }.start()
    }

    /** Called by the signal watcher every half hour. Updates by itself only at night, with the screen off and no call going. */
    fun autoTick(ctx: Context) {
        if (!Prefs.autoUpdate(ctx)) return
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        if (hour !in 1..4) return
        if (System.currentTimeMillis() - Prefs.lastAutoCheck(ctx) < 5 * 3600_000L) return
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        if (pm.isInteractive) return
        val idle = try { ctx.getSystemService(android.telephony.TelephonyManager::class.java).callState == android.telephony.TelephonyManager.CALL_STATE_IDLE } catch (_: Exception) { true }
        if (!idle || ExtCalls.current != null) return
        if (!ctx.packageManager.canRequestPackageInstalls()) { SignalLog.dbg(ctx, "UPDATE", "auto-update skipped: installs not allowed for Ali's App"); return }
        Prefs.setLastAutoCheck(ctx, System.currentTimeMillis())
        check(ctx) { info, err ->
            if (info == null) { SignalLog.dbg(ctx, "UPDATE", "auto-update check: " + (err ?: "already the newest")); return@check }
            SignalLog.dbg(ctx, "UPDATE", "auto-update: installing ${info.tag}")
            install(ctx, info, quiet = true) { e -> if (e != null) SignalLog.dbg(ctx, "UPDATE", "auto-update failed: $e") }
        }
    }
}
