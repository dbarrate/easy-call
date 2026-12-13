package ca.barrate.easycall

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Small helpers for building big, high-contrast screens in code. */
fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.bigButton(text: String, color: Int, sizeSp: Float = 28f, heightDp: Int = 96): Button =
    Button(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(if (Colors.isLight(color)) Colors.bg else Color.WHITE)
        typeface = Typeface.create("serif", Typeface.BOLD)
        isAllCaps = false
        gravity = Gravity.CENTER
        letterSpacing = 0.01f
        stateListAnimator = null
        elevation = dp(4).toFloat()
        val shape = { c: Int -> GradientDrawable().apply { setColor(c); cornerRadius = dp(28).toFloat() } }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(70, 255, 255, 255)), shape(color), shape(Color.WHITE))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
        ).apply { setMargins(0, dp(8), 0, dp(8)) }
    }

/** A quiet button: plum card, thin gold outline, cream text. For everything that isn't the main action. */
fun Context.softButton(text: String, sizeSp: Float = 22f, heightDp: Int = 72): Button =
    Button(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(Colors.ink)
        typeface = Typeface.create("serif", Typeface.BOLD)
        isAllCaps = false
        gravity = Gravity.CENTER
        stateListAnimator = null
        val shape = { c: Int -> GradientDrawable().apply { setColor(c); setStroke(dp(1), Colors.gold); cornerRadius = dp(28).toFloat() } }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(60, 217, 178, 111)), shape(Colors.card), shape(Color.WHITE))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
        ).apply { setMargins(0, dp(8), 0, dp(8)) }
    }

fun Context.label(text: String, sizeSp: Float, color: Int = Colors.ink, bold: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        typeface = if (bold) Typeface.create("serif", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
        gravity = Gravity.CENTER
    }

/** Plum and gold, nothing else. "green" is gold, "red" is rose, "blue" is orchid, "pink" is gold. */
object Colors {
    val green = Color.parseColor("#D9B26F")   // "go" actions: gold
    val red = Color.parseColor("#D9607A")     // stop actions: rose
    val blue = Color.parseColor("#B98FC4")    // quiet extras: orchid
    val grey = Color.parseColor("#B9A3BD")
    val pink = Color.parseColor("#D9B26F")
    val gold = pink
    val ink = Color.parseColor("#F6EBD9")
    val bg = Color.parseColor("#2A1730")
    val bgListening = Color.parseColor("#4B1D2F")
    val card = Color.parseColor("#3A2342")
    val cardLine = Color.parseColor("#5A3F63")

    fun isLight(c: Int): Boolean =
        (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255 > 0.6
}

fun Context.versionLabel(): TextView {
    val v = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "?" }
    return label("Version $v", 16f, Colors.grey).apply { setPadding(0, dp(16), 0, dp(8)) }
}

/** "Do you want to call Daniel?" so an accidental tap never starts a call. */
fun android.app.Activity.confirmCall(what: String, onYes: () -> Unit) {
    val d = android.app.AlertDialog.Builder(this, R.style.AliDialog)
        .setTitle(what)
        .setPositiveButton("Yes, call") { _, _ -> onYes() }
        .setNegativeButton("No", null)
        .create()
    d.show()
    d.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.textSize = 24f
    d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.textSize = 24f
    d.findViewById<android.widget.TextView>(android.R.id.title)?.textSize = 28f
}
