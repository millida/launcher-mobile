package net.millida.launcher.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.millida.launcher.core.rubies.FestiveScene
import net.millida.launcher.ui.LocalReducedMotion
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

private const val FLAKES = 42
private const val BULBS = 14
private val BULB_COLORS = listOf(Color(0xFFFF5A5A), Color(0xFFFFD24A), Color(0xFF5AD06A), Color(0xFF5AB4FF))
private val SNOW = Color(0xFFF4F9FF)
private val WIRE = Color(0xFF2E4A2E)

private class Flake(val x: Float, val speed: Float, val size: Int, val phase: Float)

/**
 * The New Year over the lobby scene (desktop FestiveLayer): pixel snow behind
 * the figure, a garland along the top, fireworks on New Year's Eve. With
 * reduced motion the snow stands still and the garland does not blink.
 */
@Composable
internal fun FestiveLayer(scene: FestiveScene, snow: Boolean, modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    val flakes = remember { List(FLAKES) { Flake(Random.nextFloat(), 0.025f + Random.nextFloat() * 0.05f, 1 + Random.nextInt(2), Random.nextFloat() * 6.28f) } }
    var clock by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { clock = (it - start) / 1_000_000L }
        }
    }
    Canvas(modifier) {
        val t = clock / 1000f
        val pixel = floor(3.dp.toPx())
        if (snow) {
            for (flake in flakes) {
                val fall = (flake.phase / 6.28f + t * flake.speed) % 1f
                val y = fall * size.height
                val x = (flake.x + sin(t * 0.6f + flake.phase) * 0.015f) * size.width
                val side = pixel * flake.size
                drawRect(SNOW.copy(alpha = 0.85f), Offset(floor(x), floor(y)), Size(side, side))
            }
        }
        // The garland: a wire with bulbs that change colour in turn.
        val step = size.width / BULBS
        val sag = 8.dp.toPx()
        for (i in 0 until BULBS) {
            val cx = step * (i + 0.5f)
            val cy = 4.dp.toPx() + sag * sin((i % 2) * 3.14f / 2f)
            drawRect(WIRE, Offset(i * step, cy - 1f), Size(step, pixel / 1.5f))
            val tone = BULB_COLORS[(i + if (reduced) 0 else (t * 1.5f).toInt()) % BULB_COLORS.size]
            drawRect(tone, Offset(floor(cx - pixel), floor(cy)), Size(pixel * 2, pixel * 3))
        }
        if (scene == FestiveScene.NEWYEAR && !reduced) {
            // Fireworks: a burst every couple of seconds at a spot picked by its own number.
            for (burst in 0 until 3) {
                val cycle = t / 2.4f + burst / 3f
                val n = cycle.toInt()
                val age = cycle - n
                if (age > 0.6f) continue
                val rnd = Random(n * 7 + burst)
                val cx = size.width * (0.15f + rnd.nextFloat() * 0.7f)
                val cy = size.height * (0.15f + rnd.nextFloat() * 0.3f)
                val tone = BULB_COLORS[rnd.nextInt(BULB_COLORS.size)]
                val radius = age / 0.6f * 46.dp.toPx()
                for (ray in 0 until 10) {
                    val angle = ray * 0.628f
                    val px = cx + radius * kotlin.math.cos(angle)
                    val py = cy + radius * sin(angle)
                    drawRect(tone.copy(alpha = 1f - age / 0.6f), Offset(floor(px), floor(py)), Size(pixel, pixel))
                }
            }
        }
    }
}
