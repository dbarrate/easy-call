package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper

/** Opens the Messenger chat for a person; the accessibility helper then presses the call button. */
object MessengerLauncher {
    class Pending(val video: Boolean, val expires: Long)

    @Volatile var pending: Pending? = null

    fun stamp() = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    fun saveReport(ctx: Context, text: String) {
        ctx.getSharedPreferences("report", Context.MODE_PRIVATE).edit().putString("helper", "[" + stamp() + "] " + text).apply()
    }

    private fun installedPackage(ctx: Context): String? =
        listOf("com.facebook.orca", "com.facebook.mlite").firstOrNull {
            try { ctx.packageManager.getPackageInfo(it, 0); true } catch (_: Exception) { false }
        }

    /** Returns false if Messenger isn't installed or the chat couldn't be opened. */
    fun start(ctx: Context, id: String, video: Boolean): Boolean {
        val pkg = installedPackage(ctx) ?: return false
        val tries = listOf("https://m.me/$id", "fb-messenger://user-thread/$id")
        val app = ctx.applicationContext
        saveReport(app, "Started a Messenger call attempt. Waiting for the helper to report.")
        for (u in tries) {
            try {
                val mine = Pending(video, System.currentTimeMillis() + 25_000)
                pending = mine
                Handler(Looper.getMainLooper()).postDelayed({
                    if (pending === mine) {
                        pending = null
                        saveReport(app, "The helper received NO screen information from Messenger in 14 seconds. " +
                            "Turn Ali's App off and on again in Accessibility, then try again.")
                    }
                }, 14000)
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return true
            } catch (_: Exception) { }
        }
        pending = null
        return false
    }
}
