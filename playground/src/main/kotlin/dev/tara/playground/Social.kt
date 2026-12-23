package dev.tara.playground

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** The last thing that was posted, so the page after it can show it. */
private object Wall { var words = ""; var picture: Bitmap? = null; var where = "" }

/** A page another app hands a picture to. Like the real ones it takes a moment before the picture is there. */
abstract class Share : Page() {
    protected var picture: Bitmap? = null; protected var words = ""
    override fun onCreate(b: Bundle?) {
        words = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty(); super.onCreate(b)
        @Suppress("DEPRECATION") val u = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
        body.postDelayed({ picture = runCatching { contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) } }.getOrNull(); note("got a picture ${picture?.width}x${picture?.height}"); keep(); redo() }, 450)
    }
    private var box: EditText? = null
    protected fun keep() { box?.let { words = it.text.toString() } }
    protected fun caption(hint: String) = field(hint).also { it.setText(words); box = it }
    protected fun shown(high: Int = 380) { if (picture == null) text("Loading…", 14f, Color.DKGRAY) else body.addView(ImageView(this).apply { setImageBitmap(picture); adjustViewBounds = true; contentDescription = "Photo"; scaleType = ImageView.ScaleType.FIT_CENTER }, LinearLayout.LayoutParams(MATCH_PARENT, (high * d).toInt())) }
    protected fun top(left: String, right: String, on: Boolean = true, go: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        fun word(s: String, a: Boolean, f: () -> Unit) = TextView(context).apply { text = s; textSize = 17f; setTextColor(if (a) skin.main else skin.soft); isEnabled = a; isClickable = true; setPadding((10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt()); setOnClickListener { if (a) f() } }
        addView(word(left, true) { finish() }); addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)); addView(word(right, on, go))
    }.also { body.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    protected fun out(where: String, home: Class<*>) { keep(); Wall.words = words; Wall.picture = picture; Wall.where = where; note("POSTED to $where, words “$words”, picture ${picture?.width}x${picture?.height}"); startActivity(Intent(this, home).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)); finish() }
}

/** The feed of a pretend network, with whatever was posted on top. */
abstract class Feed(private val name: String, private val lines: List<String>) : Page() {
    override fun onResume() { super.onResume(); redo() }
    override fun build() {
        text(name, 26f); field("Search")
        if (Wall.where.isNotEmpty()) { text("Shared to ${Wall.where}", 15f); if (Wall.words.isNotEmpty()) text(Wall.words, 18f); Wall.picture?.let { p -> body.addView(ImageView(this).apply { setImageBitmap(p); adjustViewBounds = true; contentDescription = "Your photo" }, LinearLayout.LayoutParams(MATCH_PARENT, (300 * d).toInt())) } }
        for (l in lines) { text(l, 17f); row(text("Like", 14f, Color.DKGRAY).also(body::removeView), text("   Share", 14f, Color.DKGRAY).also(body::removeView)) }
    }
}

// ---- A network for work: one page, and "Post" at the top right ----

class WorkHome : Feed("Linkup", listOf("Meera started a new position as designer", "Ten things about good meetings", "Hiring: Android developers in Hyderabad"))
class WorkPost : Share() {
    override val skin = Skin(0xFFFFFFFF.toInt(), 0xFF191919.toInt(), 0xFF666666.toInt(), 0xFFEEF3F8.toInt(), 0xFF0A66C2.toInt())
    override fun build() { top("Close", "Post", picture != null || intent.type == "text/plain") { out("the feed", WorkHome::class.java) }; text("Share with: Anyone", 14f, Color.DKGRAY); caption("What do you want to talk about?"); if (intent.type != "text/plain") shown() }
}

// ---- A network for photos: "Next", "Next", and only then the words and "Share" ----

class PixHome : Feed("Pixgram", listOf("sunny_side_up: Breakfast", "kite.club: Up it goes", "old_town: Rain again"))
class PixFeed : Share() {
    private var step = 0
    override val skin = Skin(0xFF0B0B0F.toInt(), 0xFFF4F4F6.toInt(), 0xFF9A9AA5.toInt(), 0xFF22222B.toInt(), 0xFF4C8DFF.toInt())
    override fun build() = when (step) {
        0 -> { top("Cancel", "Next") { step = 1; redo() }; shown(); text("Crop", 14f, Color.DKGRAY); Unit }
        1 -> { top("Back", "Next") { step = 2; redo() }; shown(320); row(*listOf("Normal", "Dawn", "Mist", "Noir").map { n -> text("  $n  ", 15f).also { body.removeView(it); it.isClickable = true } }.toTypedArray()); Unit }
        else -> { top("Back", "Drafts") { }; shown(240); caption("Write a caption…"); text("Tag people"); text("Add location"); button("Share", true) { out("your feed", PixHome::class.java) }; Unit }
    }
}
class PixStory : Share() {
    override val skin = Skin(0xFF0B0B0F.toInt(), 0xFFF4F4F6.toInt(), 0xFF9A9AA5.toInt(), 0xFF22222B.toInt(), 0xFF4C8DFF.toInt())
    override fun build() { shown(520); button("Your story", true) { out("your story", PixHome::class.java) }; button("Close friends") { out("close friends", PixHome::class.java) } }
}

// ---- A messenger: somebody has to be picked, then "Send", then the words, then "Send" once more ----

class ChatHome : Feed("Chatty", listOf("Amma: Did you eat?", "Rahul: Match at six", "College gang: Priya sent a photo"))
class ChatSend : Share() {
    private var who: String? = null; private var ready = false; private var find = ""; private var looks = false
    private val all = listOf("My status", "College gang", "Family", "Arjun", "Divya", "Karthik", "Lakshmi", "Meera", "Neha", "Nikhil", "Pavan", "Pooja", "Rohan", "Sanjay", "Sneha", "Teja", "Usha", "Vikram", "Amma", "Rahul", "Priya")
    override fun build() {
        if (ready) { shown(430); row(caption("Add a caption…").also { body.removeView(it); it.layoutParams = LinearLayout.LayoutParams((230 * d).toInt(), WRAP_CONTENT) }, plane { out(who!!, ChatHome::class.java) }); return }
        val near = (if (find.isBlank()) all else all.filter { find.trim().lowercase() in it.lowercase() })
        if (looks) field("Search…").apply { setText(find); setSelection(find.length); requestFocus(); addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit; override fun afterTextChanged(s: android.text.Editable?) { if (s.toString() != find) { find = s.toString(); body.post { redo() } } } }) }
        else row(text("Send to…", 22f).also { body.removeView(it); it.layoutParams = LinearLayout.LayoutParams((260 * d).toInt(), WRAP_CONTENT) }, ImageButton(this).apply { setImageResource(android.R.drawable.ic_menu_search); contentDescription = "Search"; setColorFilter(skin.ink); background = null; setOnClickListener { looks = true; redo() } })
        who?.let { w -> row(text("$w  ", 18f).also { body.removeView(it); it.layoutParams = LinearLayout.LayoutParams((260 * d).toInt(), WRAP_CONTENT) }, plane { ready = true; redo() }) }
        for (n in near) button(n) { who = n; note("picked $n"); redo() }
    }
    private fun plane(go: () -> Unit) = ImageButton(this).apply { setImageResource(android.R.drawable.ic_menu_send); contentDescription = "Send"; setColorFilter(skin.main); minimumWidth = (56 * d).toInt(); setOnClickListener { go() } }
}
