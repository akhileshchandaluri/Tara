package dev.tara.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Anything that can be pressed. It gives a little under the finger, and shows a ring when reached by keyboard. */
fun Modifier.hit(label: String? = null, role: Role = Role.Button, enabled: Boolean = true, round: Dp = 20.dp, give: Float = .97f, act: () -> Unit): Modifier = composed {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val focused by touch.collectIsFocusedAsState()
    val s by animateFloatAsState(if (pressed) give else 1f, spring(dampingRatio = .55f, stiffness = 900f), label = "press")
    val ring = LocalPaints.current.ink
    graphicsLayer { scaleX = s; scaleY = s }
        .drawWithContent { drawContent(); if (focused) drawRoundRect(ring, Offset(1.dp.toPx(), 1.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), CornerRadius(round.toPx()), Stroke(2.5.dp.toPx())) }
        .clickable(touch, null, enabled, label, role, act)
}

@Composable
fun Words(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = LocalPaints.current.ink, lines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.copy(color = color), maxLines = lines, overflow = TextOverflow.Ellipsis)

enum class Tone { MAIN, PLAIN, QUIET, STOP }

@Composable
fun Press(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, tone: Tone = Tone.PLAIN, enabled: Boolean = true, act: () -> Unit) {
    val p = LocalPaints.current
    val back = when (tone) { Tone.MAIN -> p.star; Tone.PLAIN -> p.sunk; Tone.QUIET -> Color.Transparent; Tone.STOP -> p.stop }
    val ink = when (tone) { Tone.MAIN -> p.onStar; Tone.STOP -> p.onStop; else -> p.ink }
    Row(
        modifier.graphicsLayer { alpha = if (enabled) 1f else .45f }.hit(enabled = enabled, round = 26.dp, act = act).clip(RoundedCornerShape(26.dp)).background(back).defaultMinSize(minHeight = 52.dp).padding(horizontal = if (tone == Tone.QUIET) 12.dp else 20.dp, vertical = 10.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically
    ) { glyph?.let { Icon(it, color = ink, size = 20.dp) }; Words(text, style = Type.strong, color = ink, lines = 2) }
}

@Composable
fun Round(glyph: Glyph, label: String, modifier: Modifier = Modifier, back: Color = Color.Transparent, ink: Color = LocalPaints.current.ink, size: Dp = 48.dp, icon: Dp = 22.dp, enabled: Boolean = true, act: () -> Unit) =
    Box(modifier.size(size).hit(label, enabled = enabled, round = size / 2, give = .9f, act = act).clip(CircleShape).background(back).semantics { contentDescription = label }, Alignment.Center) { Icon(glyph, color = ink, size = icon) }

/** A small square of pigment with an icon, the same soft square Tara is made of. */
@Composable
fun Chit(glyph: Glyph, pigment: Pigment, solid: Boolean, size: Dp = 40.dp) =
    Box(Modifier.size(size).clip(RoundedCornerShape(size * .32f)).background(if (solid) pigment.solid else pigment.pale), Alignment.Center) { Icon(glyph, color = if (solid) pigment.on else pigment.deep, size = size * .52f) }

@Composable
fun Lever(on: Boolean, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, act: (Boolean) -> Unit) {
    val p = LocalPaints.current
    val x by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = .6f, stiffness = 700f), label = "lever")
    val back by animateColorAsState(if (on) p.ink else p.line, label = "leverBack")
    Box(modifier.size(60.dp, 48.dp).hit(label, Role.Switch, enabled, act = { act(!on) }).semantics { contentDescription = "$label, ${if (on) "on" else "off"}" }, Alignment.Center) {
        Box(Modifier.size(54.dp, 32.dp).clip(RoundedCornerShape(11.dp)).background(back)) {
            Box(Modifier.offset(4.dp + 22.dp * x, 4.dp).size(24.dp).graphicsLayer { rotationZ = 90f * x }.clip(RoundedCornerShape(8.dp)).background(if (on) p.star else p.raised))
        }
    }
}

/** A line in a list: something to read on the left, something to do on the right. */
@Composable
fun Line(title: String, sub: String? = null, modifier: Modifier = Modifier, lead: (@Composable () -> Unit)? = null, act: (() -> Unit)? = null, tail: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().then(if (act != null) Modifier.hit(give = .985f, act = act) else Modifier).defaultMinSize(minHeight = 60.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { lead(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) { Words(title, style = Type.strong); if (sub != null) Words(sub, Modifier.padding(top = 1.dp), Type.small, LocalPaints.current.soft) }
        if (tail != null) { Spacer(Modifier.width(12.dp)); tail() }
    }
}

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, action: ImeAction = ImeAction.Done, type: KeyboardType = KeyboardType.Text, mask: VisualTransformation = VisualTransformation.None, lines: Int = 1, tall: Dp = 54.dp, done: () -> Unit = {}, change: (String) -> Unit) {
    val p = LocalPaints.current
    BasicTextField(value, change, modifier.fillMaxWidth(), textStyle = Type.body.copy(color = p.ink), cursorBrush = SolidColor(p.starBack), singleLine = lines == 1, maxLines = lines, visualTransformation = mask,
        keyboardOptions = KeyboardOptions(imeAction = action, keyboardType = type), keyboardActions = KeyboardActions(onDone = { done() }, onGo = { done() }, onSend = { done() }, onSearch = { done() })) { inner ->
        Box(Modifier.clip(RoundedCornerShape(18.dp)).background(p.sunk).defaultMinSize(minHeight = tall).padding(horizontal = 18.dp, vertical = 15.dp), if (tall > 54.dp) Alignment.TopStart else Alignment.CenterStart) {
            if (value.isEmpty()) Words(hint, color = p.soft, lines = if (lines == 1) 1 else 3)
            inner()
        }
    }
}

@Composable fun Gap(h: Dp) = Spacer(Modifier.height(h))

/** A heading for a group. Sentence case, in ink, sized so it can't be mistaken for a label. */
@Composable fun Head(text: String, modifier: Modifier = Modifier) = Flex(text, modifier.fillMaxWidth(), max = androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp), lines = 1, weight = 720f, most = 118f, title = true)
