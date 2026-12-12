package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper

/** Opens the Messenger chat for a person; the accessibility helper then presses the call button. */
object MessengerLauncher {
    class Pending(val video: Boolean, val expires: Long, val name: String? = null, val fallback: String? = null, val message: String? = null) { @Volatile var stage = 0 }

    @Volatile var pending: Pending? = null

    fun stamp() = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    fun saveReport(ctx: Context, text: String) {
        ctx.getSharedPreferences("report", Context.MODE_PRIVATE).edit().putString("helper", "[" + stamp() + "] " + text).apply()
    }

    /** Messenger didn't work: say so and ring the person's phone number instead. */
    fun fallbackCall(ctx: Context, number: String?) {
        if (number.isNullOrBlank()) return
        val app = ctx.applicationContext
        val t = Talker(app, always = true)
        t.say("Messenger didn't work. Calling by phone instead.") { t.shutdown() }
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                if (app.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    app.getSystemService(android.telecom.TelecomManager::class.java)
                        .placeCall(Uri.fromParts("tel", number, null), android.os.Bundle())
                }
            } catch (_: Exception) { }
        }, 2500)
    }

    private fun installedPackage(ctx: Context): String? =
        listOf("com.facebook.orca", "com.facebook.mlite").firstOrNull {
            try { ctx.packageManager.getPackageInfo(it, 0); true } catch (_: Exception) { false }
        }

    /** Returns false if Messenger isn't installed or couldn't be opened. A plain name (spaces) is searched for inside Messenger. */
    fun start(ctx: Context, id: String, video: Boolean, fallback: String? = null, message: String? = null): Boolean {
        val pkg = installedPackage(ctx) ?: return false
        val app = ctx.applicationContext
        val byName = !Regex("[A-Za-z0-9._-]+").matches(id)
        saveReport(app, if (byName) "Started: searching Messenger for \"$id\". Waiting for the helper." else "Started: opening chat link. Waiting for the helper.")
        val mine = Pending(video, System.currentTimeMillis() + (if (byName) 40_000 else 25_000) + (if (message != null) 15_000 else 0), if (byName) id else null, fallback, message)
        val tries: List<Intent> = if (byName) {
            listOfNotNull(app.packageManager.getLaunchIntentForPackage(pkg))
        } else {
            listOf("https://m.me/$id", "fb-messenger://user-thread/$id").map { Intent(Intent.ACTION_VIEW, Uri.parse(it)).setPackage(pkg) }
        }
        for (intent in tries) {
            try {
                pending = mine
                Handler(Looper.getMainLooper()).postDelayed({
                    if (pending === mine) {
                        pending = null
                        saveReport(app, "The helper received NO screen information from Messenger. " +
                            "Turn Ali's App off and on again in Accessibility, then try again.")
                        fallbackCall(app, mine.fallback)
                    }
                }, if (message != null) 30000L else if (byName) 30000L else 14000L)
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: Exception) { }
        }
        pending = null
        return false
    }
}
