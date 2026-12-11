package ca.barrate.easycall

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(20).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
        ).apply { setMargins(0, dp(8), 0, dp(8)) }
    }

fun Context.label(text: String, sizeSp: Float, color: Int = Color.BLACK, bold: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
    }

object Colors {
    val green = Color.parseColor("#1B8A3A")
    val red = Color.parseColor("#C62828")
    val blue = Color.parseColor("#1565C0")
    val grey = Color.parseColor("#455A64")
}
