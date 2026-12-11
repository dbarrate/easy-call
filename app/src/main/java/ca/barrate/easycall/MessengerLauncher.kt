package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Opens the Messenger chat for a person; the accessibility helper then presses the call button. */
object MessengerLauncher {
    class Pending(val video: Boolean, val expires: Long)

    @Volatile var pending: Pending? = null

    private fun installedPackage(ctx: Context): String? =
        listOf("com.facebook.orca", "com.facebook.mlite").firstOrNull {
            try { ctx.packageManager.getPackageInfo(it, 0); true } catch (_: Exception) { false }
        }

    /** Returns false if Messenger isn't installed or the chat couldn't be opened. */
    fun start(ctx: Context, id: String, video: Boolean): Boolean {
        val pkg = installedPackage(ctx) ?: return false
        val tries = listOf("https://m.me/$id", "fb-messenger://user-thread/$id")
        for (u in tries) {
            try {
                pending = Pending(video, System.currentTimeMillis() + 25_000)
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
