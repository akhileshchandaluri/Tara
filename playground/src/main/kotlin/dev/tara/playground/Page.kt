package dev.tara.playground

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The colours of a pretend app: paper, text, quiet text, a button, and the button that matters. */
class Skin(val paper: Int, val ink: Int, val soft: Int, val card: Int, val main: Int, val onMain: Int = Color.WHITE)

/** A simple screen. What matters happens in the log, so a test can tell what was really pressed. */
abstract class Page : Activity() {
    lateinit var body: LinearLayout
    val d get() = resources.displayMetrics.density
    open val skin = Skin(0xFFF7F6F2.toInt(), 0xFF1D2521.toInt(), 0xFF5D6762.toInt(), 0xFFE7E8E1.toInt(), 0xFF2E6B4F.toInt())
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        @Suppress("DEPRECATION") window.apply { statusBarColor = skin.paper; navigationBarColor = skin.paper; decorView.setBackgroundColor(skin.paper)
            if (Color.luminance(skin.paper) > .5f) decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((20 * d).toInt(), (20 * d).toInt(), (20 * d).toInt(), (20 * d).toInt()) }
        build()
        if (scrolls) setContentView(ScrollView(this).apply { addView(body) }) else setContentView(body)
    }
    open val scrolls = true
    abstract fun build()
    fun redo() { body.removeAllViews(); build() }
    private fun round(c: Int, r: Float = 14f) = GradientDrawable().apply { setColor(c); cornerRadius = r * d }
    fun text(s: String, size: Float = 16f, color: Int = Color.BLACK) = TextView(this).apply { text = s; textSize = size; setTextColor(when (color) { Color.BLACK -> skin.ink; Color.DKGRAY -> skin.soft; else -> color }); if (size >= 18f) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt()) }.also(body::addView)
    /** [main] is the one button on the page that matters most. */
    fun button(s: String, main: Boolean = false, press: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 16f; stateListAnimator = null; setTextColor(if (main) skin.onMain else skin.ink); minHeight = (52 * d).toInt()
        background = RippleDrawable(ColorStateList.valueOf(0x33888888), round(if (main) skin.main else skin.card), null); setOnClickListener { press() }
    }.also { body.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (5 * d).toInt(); bottomMargin = (5 * d).toInt() }) }
    fun card(v: View) = v.also { it.background = round(skin.card) }
    fun field(hint: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply { this.hint = hint; inputType = type; setTextColor(skin.ink); setHintTextColor(skin.soft); backgroundTintList = ColorStateList.valueOf(skin.soft) }.also { body.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    fun row(vararg v: View) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; v.forEach(::addView) }.also(body::addView)
    companion object { fun note(s: String) { Log.i("Playground", s) } }
}
