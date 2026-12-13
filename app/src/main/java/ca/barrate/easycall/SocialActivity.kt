package ca.barrate.easycall

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Big buttons that open Facebook, Instagram, YouTube and her email (Outlook). */
class SocialActivity : Activity() {

    private lateinit var content: LinearLayout
    private var talker: Talker? = null
    private var heyAli: HeyAli? = null
    private var hintView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        heyAli = HeyAli(this, talker!!, Nav.Cmd.SOCIAL, "Facebook, Instagram, YouTube, Email, or Home").also {
            it.hint = { t, c -> hintView?.text = t; hintView?.setTextColor(c) }
        }
    }

    override fun onStart() {
        super.onStart()
        SignalLog.dbg(this, "SCREEN", "Social opened")
        render()
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 31)
        } else heyAli?.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 31) heyAli?.start()
    }

    override fun onStop() { heyAli?.stop(); talker?.stop(); super.onStop() }

    override fun onDestroy() { talker?.shutdown(); super.onDestroy() }

    private fun launchFor(pkgs: List<String>): Intent? {
        for (p in pkgs) packageManager.getLaunchIntentForPackage(p)?.let { return it }
        return null
    }

    private fun card(emoji: String, title: String, color: Int, pkgs: List<String>) {
        val intent = launchFor(pkgs)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply { setColor(Colors.card); setStroke(dp(1), Colors.cardLine); cornerRadius = dp(28).toFloat() }
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(8)) }
            setOnClickListener {
                if (intent != null) startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                else Toast.makeText(this@SocialActivity, "$title isn't installed on this phone", Toast.LENGTH_LONG).show()
            }
        }
        row.addView(TextView(this).apply {
            text = emoji; textSize = 34f; gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(if (intent != null) Colors.gold else Colors.grey); shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
        })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(16) }
        }
        col.addView(TextView(this).apply {
            text = title; textSize = 28f; setTextColor(Colors.ink)
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
        })
        if (intent == null) col.addView(TextView(this).apply { text = "Not installed"; textSize = 16f; setTextColor(Colors.grey) })
        row.addView(col)
        content.addView(row)
    }

    private fun render() {
        content.removeAllViews()
        content.addView(label("Social media", 32f, Colors.pink, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
        hintView = label("", 18f, Colors.grey)
        content.addView(hintView)
        card("👥", "Facebook", Color.parseColor("#3A7BD5"), listOf("com.facebook.katana", "com.facebook.lite"))
        card("📷", "Instagram", Color.parseColor("#D4537E"), listOf("com.instagram.android"))
        card("▶️", "YouTube", Color.parseColor("#E08A1E"), listOf("com.google.android.youtube"))
        card("✉️", "Email", Color.parseColor("#E08A1E"), listOf("com.microsoft.office.outlook", "com.google.android.gm", "com.google.android.gm.lite"))
        content.addView(softButton("←  Back", 22f, 72).apply { setOnClickListener { finish() } })
    }
}
