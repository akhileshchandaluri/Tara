package dev.tara.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tara.app.Tara
import dev.tara.app.run.Live
import dev.tara.engine.Act

/** Whether a step is about the picture at hand. */
val Act.pictures get() = this is Act.Snap || this is Act.Fetch || this is Act.Edit || this is Act.Post && picture || this is Act.Give || this is Act.Keep
/** Whether there is a picture to show for what is going on. */
val Live.pictures get() = acts.any { it.pictures } && (outcomes.any { it.act.pictures } || acts.first() !is Act.Snap && acts.first() !is Act.Fetch)

/** Whether it has left the phone. Nothing here can take it back then. */
val Live.out get() = outcomes.any { (it.act is Act.Post || it.act is Act.Give) && it.status == dev.tara.app.data.Status.DONE }

/** The picture at hand, held up like a print. Whatever is done to it shows at once. */
@Composable
fun Print(wide: Dp, high: Dp, modifier: Modifier = Modifier, edge: Dp = 4.dp) {
    val look by Tara.album.look.collectAsState(); val b = look ?: return
    val round = RoundedCornerShape(edge * 4.2f)
    Crossfade(b, modifier.wrapContentSize(), tween(200), label = "print") { x ->
        Image(x.asImageBitmap(), "Your picture", Modifier.sizeIn(maxWidth = wide, maxHeight = high).aspectRatio(x.width.toFloat() / x.height, matchHeightConstraintsFirst = x.height * wide.value > x.width * high.value).shadow(edge * 2.5f, round, ambientColor = Color(0x6604121F), spotColor = Color(0x8804121F)).background(Color.White, round).padding(edge).clip(RoundedCornerShape(edge * 3.2f)).fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
