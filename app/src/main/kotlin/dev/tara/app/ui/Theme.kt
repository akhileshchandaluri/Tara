package dev.tara.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.tara.app.R
import dev.tara.engine.Domain

/**
 * One family of actions, as a pigment. [solid] means the phone confirmed it. [pale] means it is only a plan.
 * [on] is text on solid, [deep] is text on pale.
 */
@Immutable
data class Pigment(val solid: Color, val on: Color, val pale: Color, val deep: Color)

@Immutable
data class Paints(
    val dark: Boolean,
    val base: Color, val raised: Color, val sunk: Color,
    val ink: Color, val soft: Color, val line: Color,
    val star: Color, val starBack: Color, val onStar: Color,
    val stop: Color, val onStop: Color,
    private val pigments: Map<Domain, Pigment>,
) {
    fun of(d: Domain) = pigments.getValue(d)
}

private val Mogra = Color(0xFFF4F7F0)
private val Ink = Color(0xFF12241B)
private val Night = Color(0xFF0E211A)
private val Chalk = Color(0xFFE6EEDF)

/** Powders from a paint shop: rani pink, turmeric, peacock, leaf, neel, geru and the green of a school blackboard. */
private val powders = mapOf(
    Domain.TIME to Color(0xFFD1105F), Domain.LIGHT to Color(0xFFFFC400), Domain.SOUND to Color(0xFF00697F), Domain.PEOPLE to Color(0xFF0A7A42),
    Domain.PLACES to Color(0xFF2F43C6), Domain.APPS to Color(0xFFB8431D), Domain.ANSWERS to Color(0xFF0F3B2C)
)

private fun day(d: Domain): Pigment = powders.getValue(d).let {
    if (d == Domain.LIGHT) Pigment(it, Ink, lerp(Mogra, it, .38f), lerp(it, Color.Black, .62f))
    else Pigment(it, Color.White, lerp(Mogra, it, .17f), lerp(it, Color.Black, .25f))
}

private fun night(d: Domain): Pigment = powders.getValue(d).let {
    when (d) {
        Domain.LIGHT -> Pigment(it, Ink, lerp(Night, it, .34f), lerp(it, Color.White, .35f))
        // Chalkboard green would vanish at night, so answers turn into chalk instead.
        Domain.ANSWERS -> Pigment(Chalk, Ink, lerp(Night, Chalk, .16f), Chalk)
        else -> Pigment(lerp(it, Color.White, .06f), Color.White, lerp(Night, it, .36f), lerp(it, Color.White, .64f))
    }
}

val DayPaints = Paints(
    dark = false, base = Mogra, raised = Color.White, sunk = Color(0xFFE5ECDD), ink = Ink, soft = Color(0xFF4C5D53), line = Color(0xFFD0DAC8),
    star = Color(0xFFFFB020), starBack = Color(0xFFF07C12), onStar = Ink, stop = Color(0xFFC8102E), onStop = Color.White, pigments = Domain.entries.associateWith(::day)
)
val NightPaints = Paints(
    dark = true, base = Night, raised = Color(0xFF173026), sunk = Color(0xFF0A1913), ink = Color(0xFFEEF5EA), soft = Color(0xFFA9BDB0), line = Color(0xFF2A4C3C),
    star = Color(0xFFFFB020), starBack = Color(0xFFF07C12), onStar = Ink, stop = Color(0xFFFF6B7A), onStop = Ink, pigments = Domain.entries.associateWith(::night)
)

/** Whether white reads better on this than ink does. */
fun Color.dim() = luminance() < .36f

val LocalPaints = staticCompositionLocalOf { DayPaints }

@OptIn(ExperimentalTextApi::class)
private fun face(weight: Int, width: Float) = Font(
    R.font.tara, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width), FontVariation.Setting("opsz", 14f))
)

/** Text people read. Headlines are drawn by [Flex], which stretches the same typeface to fit its line. */
val Reading = FontFamily(face(430, 104f), face(560, 106f), face(700, 110f))

object Type {
    val body = TextStyle(fontFamily = Reading, fontWeight = FontWeight(430), fontSize = 16.sp, lineHeight = 23.sp)
    val strong = body.copy(fontWeight = FontWeight(560))
    val small = body.copy(fontSize = 14.sp, lineHeight = 19.sp)
    val smallStrong = small.copy(fontWeight = FontWeight(560))
    val line = body.copy(fontWeight = FontWeight(560), fontSize = 20.sp, lineHeight = 26.sp)
    /** Answers. Big enough to read at arm's length, small enough for a paragraph. */
    val tell = body.copy(fontWeight = FontWeight(460), fontSize = 20.sp, lineHeight = 29.sp)
    val input = body.copy(fontSize = 18.sp, lineHeight = 24.sp)
}

@Composable
fun TaraTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val paints = remember(dark) { if (dark) NightPaints else DayPaints }
    CompositionLocalProvider(LocalPaints provides paints, content = content)
}
