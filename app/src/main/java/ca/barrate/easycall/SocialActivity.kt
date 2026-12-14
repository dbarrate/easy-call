package ca.barrate.easycall

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Her Apps page: big tiles with the real app icons. New apps she installs show up here by themselves. */
class SocialActivity : Activity() {

    private lateinit var content: LinearLayout
    private var talker: Talker? = null
    private var heyAli: HeyAli? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Themes.activityStyle(this))
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Colors.bg) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(28), dp(14), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        talker = Talker(this)
        heyAli = HeyAli(this, talker!!, Nav.Cmd.SOCIAL, "an app's name, Home, Phone, or Text messages")
    }

    override fun onStart() {
        super.onStart()
        SignalLog.dbg(this, "SCREEN", "Apps opened")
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

    private fun tile(e: Apps.Entry): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(16), dp(8), dp(14))
            background = GradientDrawable().apply {
                setColor(Colors.card); cornerRadius = dp(24).toFloat()
                setStroke(dp(if (e.missing) 2 else 1), if (e.missing) Colors.gold else Colors.cardLine)
            }
            elevation = dp(3).toFloat()
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
            setOnClickListener { Apps.open(this@SocialActivity, e) }
        }
        if (e.missing) {
            box.addView(TextView(this).apply {
                text = "🥗"; textSize = 34f; gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(Colors.gold); shape = GradientDrawable.OVAL }
                layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
            })
        } else {
            box.addView(ImageView(this).apply {
                try { setImageDrawable(packageManager.getApplicationIcon(e.pkg)) } catch (_: Exception) { }
                layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
            })
        }
        box.addView(TextView(this).apply {
            text = e.label; textSize = 22f; setTextColor(Colors.ink); gravity = Gravity.CENTER
            maxLines = 2
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            setPadding(0, dp(8), 0, 0)
        })
        if (e.missing) box.addView(TextView(this).apply {
            text = "Tap to install"; textSize = 16f; setTextColor(Colors.gold); gravity = Gravity.CENTER
        })
        return box
    }

    private fun render() {
        content.removeAllViews()
        content.addView(label("Apps", 32f, Colors.pink, bold = true))
        content.addView(heyAli!!.makeLine())
        val list = Apps.shown(this)
        list.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { row.addView(tile(it)) }
            if (pair.size == 1) row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(6), 0, dp(6), 0) } })
            content.addView(row)
        }
        content.addView(softButton("←  Back", 22f, 72).apply { setOnClickListener { finish() } })
    }
}
