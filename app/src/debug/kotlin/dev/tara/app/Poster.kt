package dev.tara.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import dev.tara.app.ui.Flex
import dev.tara.app.ui.Glyph
import dev.tara.app.ui.LocalHeaven
import dev.tara.app.ui.LocalPaints
import dev.tara.app.ui.Mood
import dev.tara.app.ui.Sheet
import dev.tara.app.ui.Sky
import dev.tara.app.ui.Star
import dev.tara.app.ui.StarState
import dev.tara.app.ui.Type
import dev.tara.app.ui.Words
import dev.tara.app.ui.dim
import dev.tara.app.ui.patang
import dev.tara.engine.Domain

/**
 * Draws the pictures on the project's page, with the same sky, kites and star as the app. Only part of the debug build:
 * adb shell am start -n dev.tara.pocket/dev.tara.app.Poster --es show hero
 */
class Poster : ComponentActivity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        enableEdgeToEdge()
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        val show = intent.getStringExtra("show") ?: "hero"
        setContent { Shell { if (show == "loop") Loop() else Hero() } }
    }
}

/** One wish on a string: where its kite hangs, as shares of the picture, how it leans, and how far its name is moved out of the string's way. */
private class Wish(val text: String, val glyph: Glyph, val d: Domain, val x: Float, val y: Float, val lean: Float, val aside: Dp, val size: Dp = 104.dp)

private val WISHES = listOf(
    Wish("Text Asha I’m late", Glyph.MESSAGE, Domain.PEOPLE, .525f, .205f, -9f, (-46).dp),
    Wish("Play chess for me", Glyph.PAWN, Domain.APPS, .690f, .165f, -3f, 70.dp, 116.dp),
    Wish("Skip this part", Glyph.NEXT, Domain.SOUND, .855f, .190f, 9f, 44.dp),
    Wish("Wake me at 6:30", Glyph.ALARM, Domain.TIME, .900f, .575f, 13f, 6.dp, 94.dp),
    Wish("Draw a whale", Glyph.BRUSH, Domain.PLACES, .490f, .565f, -13f, (-34).dp, 94.dp),
)

private fun DrawScope.thread(from: Offset, to: Offset, ink: Color) {
    val mid = Offset((from.x + to.x) / 2, (from.y + to.y) / 2 + 16.dp.toPx())
    drawPath(Path().apply { moveTo(from.x, from.y); quadraticTo(mid.x, mid.y, to.x, to.y) }, ink, .5f, Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
}

@Composable
private fun Hero() = BoxWithConstraints(Modifier.fillMaxSize()) {
    val sky = LocalHeaven.current; val p = LocalPaints.current; val w = maxWidth; val h = maxHeight
    val star = remember { StarState().apply { mood = Mood.HAPPY } }
    Sky(sky, Modifier.fillMaxSize(), true, .26f, clouds = .5f)
    val x = .715f; val y = .665f
    Box(Modifier.fillMaxSize().drawBehind {
        val her = Offset(size.width * x, size.height * y)
        for (k in WISHES) thread(Offset(size.width * k.x, size.height * k.y + k.size.toPx() * .5f), her, sky.ink)
        for (k in WISHES) { val at = Offset(size.width * k.x, size.height * k.y); rotate(k.lean, at) { patang(at, k.size.toPx(), p.of(k.d), k.glyph, if (sky.night > .5f) .35f else 1f, .4f) } }
    })
    val shade = Shadow(if (sky.dim) Color.Black.copy(alpha = .5f) else Color.White.copy(alpha = .8f), blurRadius = 14f)
    for (k in WISHES) Words(
        k.text, Modifier.offset(w * k.x - 90.dp + k.aside, h * k.y + k.size * .72f).width(180.dp),
        Type.strong.copy(fontSize = 17.sp, textAlign = TextAlign.Center, shadow = shade), sky.ink, 1
    )
    val big = h * .46f
    Star(star, big, Modifier.offset(w * x - big / 2, h * y - big / 2), still = true)
    Column(Modifier.offset(w * .045f, h * .11f).width(w * .36f)) {
        Flex("Tara", Modifier.fillMaxWidth(), sky.ink, max = 190.sp, lines = 1, weight = 900f, title = true)
        Words("Say what you need.\nShe does it on your phone.", Modifier, Type.line.copy(fontSize = 27.sp, lineHeight = 35.sp, shadow = shade), sky.ink)
    }
}

private class Part(val mood: Mood, val glyph: Glyph, val d: Domain, val title: String, val text: String)

private val PARTS = listOf(
    Part(Mood.LISTENING, Glyph.MIC, Domain.SOUND, "She hears you", "In every app, also over a video. Its own sound is taken out first."),
    Part(Mood.ASKING, Glyph.HELP, Domain.PLACES, "She understands", "In milliseconds on the phone. What’s new goes to FreeAI."),
    Part(Mood.WORKING, Glyph.TAP, Domain.APPS, "She does it", "Taps, types and scrolls in the app that’s open, step by step."),
    Part(Mood.HAPPY, Glyph.CHECK, Domain.PEOPLE, "She looks again", "Only when the screen shows it does she say that it’s done."),
)

@Composable
private fun Loop() = BoxWithConstraints(Modifier.fillMaxSize()) {
    val sky = LocalHeaven.current; val p = LocalPaints.current; val w = maxWidth; val h = maxHeight
    Sky(sky, Modifier.fillMaxSize(), true, .26f, clouds = .5f)
    val at = listOf(.33f, .25f, .29f, .21f)
    Box(Modifier.fillMaxSize().drawBehind {
        fun her(i: Int) = Offset(size.width * (.125f + .25f * i), size.height * at[i])
        for (i in 0..2) thread(her(i), her(i + 1), sky.ink)
        PARTS.forEachIndexed { i, k -> val c = her(i) + Offset(64.dp.toPx(), -34.dp.toPx()); rotate(12f, c) { patang(c, 54.dp.toPx(), p.of(k.d), k.glyph, if (sky.night > .5f) .35f else 1f, .3f) } }
    })
    PARTS.forEachIndexed { i, k ->
        val star = remember { StarState().apply { mood = k.mood; gaze = Offset(if (i == 3) 0f else .7f, if (i == 2) .8f else 0f) } }
        Star(star, 118.dp, Modifier.offset(w * (.125f + .25f * i) - 59.dp, h * at[i] - 59.dp), still = true)
    }
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 20.dp), Arrangement.spacedBy(0.dp)) {
        PARTS.forEach { k ->
            Sheet(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 12.dp)) {
                    Flex(k.title, Modifier.fillMaxWidth(), max = 25.sp, lines = 1, weight = 860f, title = true)
                    Words(k.text, Modifier.padding(top = 6.dp), Type.body.copy(fontSize = 16.sp, lineHeight = 22.sp), p.soft)
                }
            }
        }
    }
}
