package ca.barrate.easycall

import android.content.Context
import android.content.Intent
import android.widget.Toast

/** What she can say after "Hey Ali", on any screen. */
object Nav {
    enum class Cmd { PHONE, TEXT, SOCIAL, APP, FACEBOOK, INSTAGRAM, YOUTUBE, EMAIL, BANK, HOME, SETUP }

    @Volatile private var apps: List<Apps.Entry> = emptyList()
    fun registerApps(l: List<Apps.Entry>) { apps = l }

    /** An app whose name she said, like "open factor" or "maps". */
    fun matchApp(said: String): Apps.Entry? {
        val t = said.lowercase()
        return apps.firstOrNull { e ->
            val n = e.label.lowercase().trim()
            n.length >= 3 && (t.contains(n) || (e.pkg == Apps.FACTOR && ("meal" in t || "meals" in t)))
        }
    }

    fun parse(s: String): Cmd? {
        val t = s.lowercase()
        val w = t.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        return when {
            "facebook" in t && "messenger" !in t -> Cmd.FACEBOOK
            "instagram" in t -> Cmd.INSTAGRAM
            "youtube" in t || "you tube" in t -> Cmd.YOUTUBE
            "bank" in t || "banking" in t || "cibc" in t -> Cmd.BANK
            "email" in t || "e-mail" in t || "gmail" in t || "mail" in w || "outlook" in t -> Cmd.EMAIL
            "social" in t || "apps" in w || "app" in w -> Cmd.SOCIAL
            "setup" in w || "settings" in w || "setting" in w -> Cmd.SETUP
            "home" in w || "main" in w || "menu" in w || ("back" in w && "call" !in w) -> Cmd.HOME
            "text" in t || "message" in t || "sms" in t -> Cmd.TEXT
            "phone" in t || "call" in t || "ring" in t || "dial" in t -> Cmd.PHONE
            matchApp(t) != null -> Cmd.APP
            else -> null
        }
    }

    private val fillers = setOf("open", "the", "call", "phone", "text", "message", "messages", "messaging", "social", "media", "app", "apps", "please", "a", "to", "ring", "dial", "send", "go", "on", "my", "facebook", "instagram", "youtube", "you", "tube", "bank", "banking", "cibc", "outlook", "email", "mail", "gmail", "regular", "by", "messenger", "video", "home", "main", "screen", "back", "menu", "setup", "settings", "ali", "hey", "yes")

    /** The words left after the command words: a person's name, if she said one. */
    fun leftover(said: String) = said.lowercase().split(" ", ",", ".").filter { it.isNotBlank() && it !in fillers }

    fun execute(act: Context, cmd: Cmd, said: String) {
        fun go(i: Intent) = act.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val who = if (leftover(said).isNotEmpty()) said else null
        SignalLog.dbg(act, "NAV", "${act.javaClass.simpleName} -> $cmd (name: $who)")
        fun launchApp(pkgs: List<String>, title: String) {
            val i = pkgs.firstNotNullOfOrNull { act.packageManager.getLaunchIntentForPackage(it) }
            if (i != null) act.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else Toast.makeText(act, "$title isn't installed", Toast.LENGTH_LONG).show()
        }
        when (cmd) {
            Cmd.PHONE -> act.startActivity(Intent(act, VoiceHomeActivity::class.java).apply { who?.let { putExtra("who", it) } })
            Cmd.TEXT -> if (who == null) go(Intent(act, MessagesActivity::class.java))
                else go(Intent(act, TextActivity::class.java).putExtra("who", who))
            Cmd.SOCIAL -> go(Intent(act, SocialActivity::class.java))
            Cmd.APP -> matchApp(said)?.let { Apps.open(act, it) }
            Cmd.FACEBOOK -> launchApp(listOf("com.facebook.katana", "com.facebook.lite"), "Facebook")
            Cmd.INSTAGRAM -> launchApp(listOf("com.instagram.android"), "Instagram")
            Cmd.YOUTUBE -> launchApp(listOf("com.google.android.youtube"), "YouTube")
            Cmd.EMAIL -> launchApp(listOf("com.microsoft.office.outlook", "com.google.android.gm", "com.google.android.gm.lite"), "Email")
            Cmd.BANK -> {
                val i = act.packageManager.getLaunchIntentForPackage(Prefs.BANK_PKG)
                if (i != null) act.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                else Toast.makeText(act, "The CIBC app isn't installed on this phone", Toast.LENGTH_LONG).show()
            }
            Cmd.HOME -> go(Intent(act, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            Cmd.SETUP -> go(Intent(act, MainActivity::class.java))
        }
    }
}
