package ca.barrate.easycall

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Her texts, inside the app: a list of conversations. */
class MessagesActivity : Activity() {

    private lateinit var content: LinearLayout
    private var talker: Talker? = null
    private var heyAli: HeyAli? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.activityStyle(this))
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        heyAli = HeyAli(this, talker!!, Nav.Cmd.TEXT, "who to text, Home, Phone, or Social media") { said ->
            if (Nav.leftover(said).isNotEmpty()) Nav.execute(this, Nav.Cmd.TEXT, said) else heyAli?.start()
        }
    }

    override fun onResume() {
        super.onResume()
        SignalLog.dbg(this, "SCREEN", "Messages opened")
        render()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) heyAli?.start()
    }

    override fun onPause() { heyAli?.stop(); talker?.stop(); super.onPause() }
    override fun onDestroy() { talker?.shutdown(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        render()
    }

    private fun whenText(t: Long): String {
        val now = System.currentTimeMillis()
        val day = 24 * 3600_000L
        return when {
            now - t < day -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(t))
            now - t < 7 * day -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(t))
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(t))
        }
    }

    private fun render() {
        content.removeAllViews()
        content.addView(label("Messages", 32f, Colors.pink, bold = true))
        heyAli?.let { content.addView(it.makeLine()) }

        content.addView(bigButton("✏️  New text (say who)", Colors.green, 24f, 84).apply {
            setOnClickListener { startActivity(Intent(this@MessagesActivity, TextActivity::class.java)) }
        })

        if (!Sms.canRead(this)) {
            content.addView(label("Allow Ali's App to read your texts to see them here.", 18f, Colors.grey).apply { setPadding(0, dp(8), 0, dp(4)) })
            content.addView(softButton("Allow texts", 22f, 72).apply {
                setOnClickListener {
                    requestPermissions(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS), 41)
                }
            })
        } else {
            if (!Sms.isDefault(this)) {
                content.addView(label("Ali's App isn't her texting app yet, so new texts still arrive in the old one.", 16f, Colors.grey).apply { setPadding(0, dp(8), 0, dp(4)) })
                content.addView(softButton("Make Ali's App her texting app", 20f, 72).apply {
                    setOnClickListener {
                        val rm = getSystemService(RoleManager::class.java)
                        if (rm.isRoleAvailable(RoleManager.ROLE_SMS)) startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS), 4)
                    }
                })
            }
            val threads = Sms.threads(this)
            if (threads.isEmpty()) content.addView(label("No texts yet", 20f, Colors.grey).apply { setPadding(0, dp(16), 0, 0) })
            threads.forEach { content.addView(row(it)) }
        }
        content.addView(softButton("←  Back", 20f, 64).apply { setOnClickListener { finish() } })
    }

    private fun row(t: Sms.Thread): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                setColor(Colors.card)
                setStroke(dp(1), if (t.unread > 0) Colors.gold else Colors.cardLine)
                cornerRadius = dp(24).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(8)) }
            setOnClickListener {
                startActivity(Intent(this@MessagesActivity, ThreadActivity::class.java).putExtra("thread", t.id).putExtra("address", t.address))
            }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(TextView(this).apply {
            text = Sms.nameFor(this@MessagesActivity, t.address) + if (t.unread > 0) "   ● ${t.unread} new" else ""
            textSize = 24f
            setTextColor(if (t.unread > 0) Colors.gold else Colors.ink)
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        top.addView(TextView(this).apply { text = whenText(t.last.date); textSize = 14f; setTextColor(Colors.grey) })
        box.addView(top)
        box.addView(TextView(this).apply {
            text = (if (t.last.incoming) "" else "You: ") + t.last.body
            textSize = 18f
            setTextColor(Colors.grey)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.START
        })
        return box
    }
}
