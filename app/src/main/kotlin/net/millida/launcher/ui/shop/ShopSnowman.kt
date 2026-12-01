package net.millida.launcher.ui.shop

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.millida.launcher.R
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.Festive
import net.millida.launcher.ui.LocalReducedMotion
import net.millida.launcher.ui.MillidaCut
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.pixelSurface
import java.time.Instant

private const val DAY_MS = 86_400_000L

/**
 * Millida's snowman at the top of the shop in the festive season (desktop
 * ShopSnowman): layers drawn pixel on pixel, so they stack in one box; he
 * breathes, looks about, his hat and scarf sway and the clock hand ticks.
 * Next to him a cloud counts down to the end of the event.
 */
@Composable
internal fun ShopSnowman(seasonEndsAt: String?, modifier: Modifier = Modifier) {
    val colors = millida
    val now by rememberNow(1_000L)
    val sent = seasonEndsAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    val end = sent ?: Festive.seasonEnd(now)
    val left = (end - now).coerceAtLeast(0L)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .pixelSurface(colors.surface2, MillidaCut.plate)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(tr("До конца события"), style = MillidaType.small, color = colors.fgSubtle)
            Text(
                if (left >= DAY_MS) tr("{d} д {h} ч", left / DAY_MS, (left % DAY_MS) / 3_600_000L) else timerText(left),
                style = MillidaType.pixel.copy(fontWeight = FontWeight.Black),
                color = colors.fg,
            )
        }
        SnowmanFigure(Modifier.size(112.dp))
    }
}

@Composable
private fun SnowmanFigure(modifier: Modifier) {
    val still = LocalReducedMotion.current
    val motion = rememberInfiniteTransition(label = "snowman")
    fun swing(ms: Int) = infiniteRepeatable<Float>(tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing), RepeatMode.Reverse)
    val breath by motion.animateFloat(1f, 1.02f, swing(2400), label = "breath")
    val look by motion.animateFloat(5f, -2f, swing(3000), label = "look")
    val hat by motion.animateFloat(-1.5f, 1.5f, swing(3600), label = "hat")
    val pom by motion.animateFloat(-5f, 5f, swing(3000), label = "pom")
    val tail by motion.animateFloat(-4f, 4f, swing(1800), label = "tail")
    val tick by motion.animateFloat(0f, 12f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "tick")
    fun Modifier.turn(degrees: Float, x: Float, y: Float) =
        if (still) this else graphicsLayer { rotationZ = degrees; transformOrigin = TransformOrigin(x, y) }
    Box(modifier) {
        Layer(R.drawable.ny_snowman_shadow)
        Box(Modifier.fillMaxSize().then(if (still) Modifier else Modifier.graphicsLayer { scaleY = breath; transformOrigin = TransformOrigin(0.5f, 0.9163f) })) {
            Layer(R.drawable.ny_snowman_arm_r)
            Layer(R.drawable.ny_snowman_body)
            Box(Modifier.fillMaxSize().turn(look, 0.5f, 0.5914f)) {
                Layer(R.drawable.ny_snowman_head)
                Layer(R.drawable.ny_snowman_eyes)
                Box(Modifier.fillMaxSize().turn(hat, 0.5f, 0.3883f)) {
                    Layer(R.drawable.ny_snowman_hat)
                    Box(Modifier.fillMaxSize().turn(pom, 0.5175f, 0.289f)) { Layer(R.drawable.ny_snowman_pompom) }
                }
            }
            Layer(R.drawable.ny_snowman_scarf)
            Box(Modifier.fillMaxSize().turn(tail, 0.5121f, 0.6131f)) { Layer(R.drawable.ny_snowman_scarf_tail) }
            Layer(R.drawable.ny_snowman_arm_l)
            Layer(R.drawable.ny_snowman_clock)
            // The hand steps a twelfth of the dial a second, like the desktop's steps(12).
            Box(Modifier.fillMaxSize().turn(tick.toInt() * 30f, 0.6904f, 0.5545f)) { Layer(R.drawable.ny_snowman_hand) }
        }
    }
}

@Composable
private fun Layer(@DrawableRes id: Int) {
    Image(ImageBitmap.imageResource(id), contentDescription = null, modifier = Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
}
