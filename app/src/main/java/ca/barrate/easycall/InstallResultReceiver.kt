package ca.barrate.easycall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

/** Android tells us here when it needs the user's tap to finish installing. */
class InstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (i.getBooleanExtra("quiet", false)) {
                    // Android wants a tap, and it's the middle of the night. Leave it; the Update button in Settings still works.
                    SignalLog.dbg(c, "UPDATE", "auto-update needs a tap, left for later")
                    return
                }
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (confirm != null) c.startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> if (i.getBooleanExtra("quiet", false)) SignalLog.dbg(c, "UPDATE", "auto-update did not install (status ${i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)})") else Toast.makeText(c, "Update didn't install", Toast.LENGTH_LONG).show()
        }
    }
}
