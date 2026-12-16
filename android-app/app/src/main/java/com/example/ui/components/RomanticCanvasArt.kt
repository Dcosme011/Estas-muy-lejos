package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.BurstEvent
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.RomanticPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

fun Modifier.watercolorRoseBackground(palette: RomanticPalette): Modifier = this.drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(palette.bgTop, palette.bgMid, palette.bgBot)
        )
    )
    // Top-right soft watercolor halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(palette.haloTop, Color.Transparent),
            center = Offset(size.width * 0.92f, size.height * 0.06f),
            radius = size.width * 0.65f
        ),
        center = Offset(size.width * 0.92f, size.height * 0.06f),
        radius = size.width * 0.65f
    )
    // Bottom-left soft watercolor halo
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(palette.haloBottom, Color.Transparent),
            center = Offset(size.width * 0.08f, size.height * 0.92f),
            radius = size.width * 0.72f
        ),
        center = Offset(size.width * 0.08f, size.height * 0.92f),
        radius = size.width * 0.72f
    )
}

/**
 * Progressive corner cobwebs and moody vignette overlay matching index.html / styles.css.
 */
@Composable
fun NeglectWebOverlay(
    modifier: Modifier = Modifier
) {
    val palette = LocalRomanticPalette.current
    if (palette.webOpacity <= 0.005f && palette.vignetteOpacity <= 0.005f) return

    Box(modifier = modifier.fillMaxSize()) {
        // Dark outer vignette
        if (palette.vignetteOpacity > 0.005f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = maxOf(size.width, size.height) * 0.95f
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        1.0f to Color(0xE618141F).copy(alpha = palette.vignetteOpacity * 2.4f),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = radius
                    )
                )
            }
        }

        // Top-left corner spiderweb
        Canvas(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(210.dp)
                .alpha(palette.webOpacity)
        ) {
            drawCornerSpiderWeb(strokeColor = palette.webStroke, rotated180 = false)
        }

        // Bottom-right corner spiderweb (rotated 180 deg)
        Canvas(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(210.dp)
                .alpha(palette.webOpacity)
        ) {
            drawCornerSpiderWeb(strokeColor = palette.webStroke, rotated180 = true)
        }
    }
}

private fun DrawScope.drawCornerSpiderWeb(
    strokeColor: Color,
    rotated180: Boolean
) {
    val sx = size.width / 220f
    val sy = size.height / 220f
    val stroke = Stroke(width = 1.45f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round)

    rotate(degrees = if (rotated180) 180f else 0f) {
        val path = Path().apply {
            // Spokes from corner (0,0)
            moveTo(0f, 0f); lineTo(220f * sx, 0f)
            moveTo(0f, 0f); lineTo(0f, 220f * sy)
            moveTo(0f, 0f); lineTo(220f * sx, 220f * sy)
            moveTo(0f, 0f); lineTo(220f * sx, 73f * sy)
            moveTo(0f, 0f); lineTo(73f * sx, 220f * sy)

            // Concentric silk threads (matching SVG quadratic arcs at 55, 110, 165)
            moveTo(0f, 55f * sy); quadraticTo(55f * sx, 55f * sy, 55f * sx, 0f)
            moveTo(0f, 110f * sy); quadraticTo(110f * sx, 110f * sy, 110f * sx, 0f)
            moveTo(0f, 165f * sy); quadraticTo(165f * sx, 165f * sy, 165f * sx, 0f)
            moveTo(55f * sx, 0f); quadraticTo(55f * sx, 55f * sy, 0f, 55f * sy)
            moveTo(110f * sx, 0f); quadraticTo(110f * sx, 110f * sy, 0f, 110f * sy)
            moveTo(165f * sx, 0f); quadraticTo(165f * sx, 165f * sy, 0f, 165f * sy)
        }
        drawPath(path = path, color = strokeColor, style = stroke)
    }
}

@Composable
fun BotanicalRoseCorner(
    modifier: Modifier = Modifier,
    rotated180: Boolean = false,
    tint: Color = LocalRomanticPalette.current.rosePrimary.copy(alpha = 0.24f)
) {
    Canvas(modifier = modifier.size(104.dp)) {
        val sx = size.width / 100f
        val sy = size.height / 110f
        rotate(if (rotated180) 180f else 0f) {
            val outer = Path().apply {
                moveTo(54f * sx, 22f * sy)
                cubicTo(44f * sx, 14f * sy, 28f * sx, 20f * sy, 30f * sx, 34f * sy)
                cubicTo(32f * sx, 47f * sy, 48f * sx, 52f * sy, 58f * sx, 44f * sy)
                cubicTo(69f * sx, 36f * sy, 66f * sx, 19f * sy, 51f * sx, 16f * sy)
                cubicTo(36f * sx, 13f * sy, 21f * sx, 25f * sy, 23f * sx, 41f * sy)
                cubicTo(25f * sx, 57f * sy, 44f * sx, 65f * sy, 62f * sx, 56f * sy)
                cubicTo(76f * sx, 48f * sy, 79f * sx, 28f * sy, 67f * sx, 16f * sy)
            }
            drawPath(outer, color = tint, style = Stroke(width = 1.5f * sx, cap = StrokeCap.Round))

            val inner = Path().apply {
                moveTo(46f * sx, 31f * sy)
                cubicTo(43f * sx, 27f * sy, 37f * sx, 29f * sy, 38f * sx, 34f * sy)
                cubicTo(39f * sx, 39f * sy, 46f * sx, 40f * sy, 50f * sx, 36f * sy)
                cubicTo(53f * sx, 32f * sy, 50f * sx, 25f * sy, 44f * sx, 25f * sy)
            }
            drawPath(inner, color = tint, style = Stroke(width = 1.35f * sx, cap = StrokeCap.Round))

            val stem = Path().apply {
                moveTo(48f * sx, 61f * sy)
                cubicTo(47f * sx, 75f * sy, 43f * sx, 88f * sy, 36f * sx, 100f * sy)
            }
            drawPath(stem, color = tint, style = Stroke(width = 1.4f * sx, cap = StrokeCap.Round))

            val leftLeaf = Path().apply {
                moveTo(45f * sx, 75f * sy)
                cubicTo(35f * sx, 71f * sy, 26f * sx, 74f * sy, 23f * sx, 81f * sy)
                cubicTo(31f * sx, 84f * sy, 40f * sx, 82f * sy, 45f * sx, 75f * sy)
                close()
            }
            drawPath(leftLeaf, color = tint, style = Stroke(width = 1.25f * sx, join = StrokeJoin.Round))

            val rightLeaf = Path().apply {
                moveTo(43f * sx, 85f * sy)
                cubicTo(53f * sx, 81f * sy, 62f * sx, 84f * sy, 65f * sx, 91f * sy)
                cubicTo(57f * sx, 94f * sy, 48f * sx, 92f * sy, 43f * sx, 85f * sy)
                close()
            }
            drawPath(rightLeaf, color = tint, style = Stroke(width = 1.25f * sx, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun MiniRoseEmblem(
    modifier: Modifier = Modifier,
    tint: Color = LocalRomanticPalette.current.rosePrimary
) {
    Canvas(modifier = modifier.size(width = 24.dp, height = 32.dp)) {
        val sx = size.width / 28f
        val sy = size.height / 38f

        val bloom = Path().apply {
            moveTo(16f * sx, 7f * sy)
            cubicTo(12f * sx, 4f * sy, 7f * sx, 7f * sy, 8f * sx, 12f * sy)
            cubicTo(9f * sx, 17f * sy, 15f * sx, 19f * sy, 19f * sx, 15f * sy)
            cubicTo(23f * sx, 12f * sy, 21f * sx, 5f * sy, 15f * sx, 5f * sy)
            cubicTo(9f * sx, 5f * sy, 4f * sx, 10f * sy, 5f * sx, 16f * sy)
            cubicTo(6f * sx, 22f * sy, 14f * sx, 25f * sy, 21f * sx, 21f * sy)
        }
        drawPath(bloom, color = tint, style = Stroke(width = 1.55f * sx, cap = StrokeCap.Round))

        val stem = Path().apply {
            moveTo(14f * sx, 23f * sy)
            cubicTo(14f * sx, 28f * sy, 12f * sx, 32f * sy, 10f * sx, 35f * sy)
        }
        drawPath(stem, color = tint, style = Stroke(width = 1.45f * sx, cap = StrokeCap.Round))

        val leaf = Path().apply {
            moveTo(13f * sx, 28f * sy)
            cubicTo(9f * sx, 26f * sy, 6f * sx, 28f * sy, 5f * sx, 30f * sy)
            cubicTo(8f * sx, 31f * sy, 11f * sx, 30f * sy, 13f * sx, 28f * sy)
            close()
        }
        drawPath(leaf, color = tint, style = Stroke(width = 1.25f * sx, join = StrokeJoin.Round))
    }
}

private data class PetalSpec(
    val xFraction: Float,
    val phaseOffset: Float,
    val speedMultiplier: Float,
    val sizeScale: Float,
    val swayAmplitude: Float
)

@Composable
fun AmbientPetalsOverlay(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled) return
    val desat = LocalRomanticPalette.current.petalDesaturation

    val petals = remember {
        List(9) { idx ->
            PetalSpec(
                xFraction = ((idx + 0.5f) / 9f).coerceIn(0.05f, 0.95f),
                phaseOffset = (idx * 0.137f) % 1f,
                speedMultiplier = 0.8f + (idx % 3) * 0.22f,
                sizeScale = 0.8f + (idx % 4) * 0.16f,
                swayAmplitude = 18f + (idx % 3) * 14f
            )
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "ambientPetals")
    val progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "petalProgress"
    )

    val lightPetalColor = lerp(Color(0xFFFDE8EE), Color(0xFFB5AEB8), desat)
    val deepPetalColor = lerp(Color(0xFFEBAEC0), Color(0xFF7D7682), desat)

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        for (p in petals) {
            val t = ((progress * p.speedMultiplier) + p.phaseOffset) % 1f
            val y = -40f + t * (h + 80f)
            val x = p.xFraction * w + sin(t * 6.28318f) * p.swayAmplitude
            val alpha = when {
                t < 0.12f -> (t / 0.12f) * 0.34f
                t > 0.85f -> ((1f - t) / 0.15f) * 0.34f
                else -> 0.34f
            }
            val petalW = 14f * p.sizeScale * density
            val petalH = 19f * p.sizeScale * density

            rotate(degrees = t * 320f, pivot = Offset(x, y)) {
                val path = Path().apply {
                    moveTo(x, y - petalH * 0.5f)
                    cubicTo(
                        x + petalW * 0.65f, y - petalH * 0.3f,
                        x + petalW * 0.55f, y + petalH * 0.4f,
                        x, y + petalH * 0.5f
                    )
                    cubicTo(
                        x - petalW * 0.55f, y + petalH * 0.35f,
                        x - petalW * 0.65f, y - petalH * 0.25f,
                        x, y - petalH * 0.5f
                    )
                    close()
                }
                drawPath(
                    path = path,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            lightPetalColor.copy(alpha = alpha),
                            deepPetalColor.copy(alpha = alpha)
                        ),
                        center = Offset(x - petalW * 0.15f, y - petalH * 0.15f),
                        radius = petalH
                    )
                )
            }
        }
    }
}

private data class BurstParticle(
    val emoji: String,
    val xFraction: Float,
    val delayMs: Long,
    val durationMs: Int,
    val fontSizeSp: Float,
    val startRot: Float,
    val endRot: Float
)

@Composable
fun EmojiBurstOverlay(
    burstEvent: BurstEvent?,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (burstEvent == null) return

    val particles = remember(burstEvent.id) {
        val accents = listOf(burstEvent.emoji, burstEvent.emoji, burstEvent.emoji, "🌹", "🌸", "✨")
        List(16) { i ->
            BurstParticle(
                emoji = accents[i % accents.size],
                xFraction = 0.08f + Random.nextFloat() * 0.82f,
                delayMs = i * 70L,
                durationMs = 2400 + Random.nextInt(1200),
                fontSizeSp = 22f + Random.nextInt(15),
                startRot = -12f + Random.nextFloat() * 24f,
                endRot = -20f + Random.nextFloat() * 40f
            )
        }
    }

    val animatables = remember(burstEvent.id) { particles.map { Animatable(0f) } }

    LaunchedEffect(burstEvent.id) {
        val jobs = particles.mapIndexed { index, spec ->
            launch {
                delay(spec.delayMs)
                animatables[index].animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = spec.durationMs)
                )
            }
        }
        jobs.forEach { it.join() }
        onFinished()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxW = constraints.maxWidth.toFloat()
        val maxH = constraints.maxHeight.toFloat()
        particles.forEachIndexed { index, spec ->
            val p = animatables[index].value
            if (p > 0f && p < 1f) {
                val yPx = maxH + 40f - (p * (maxH * 0.96f))
                val xPx = spec.xFraction * maxW
                val alpha = when {
                    p < 0.16f -> p / 0.16f
                    p > 0.78f -> (1f - p) / 0.22f
                    else -> 1f
                }
                val scale = if (p < 0.18f) 0.6f + (p / 0.18f) * 0.55f else 1.15f - ((p - 0.18f) * 0.2f)
                val rotation = spec.startRot + (spec.endRot - spec.startRot) * p

                Text(
                    text = spec.emoji,
                    fontSize = spec.fontSizeSp.sp,
                    modifier = Modifier
                        .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                        .scale(scale)
                        .rotate(rotation)
                        .alpha(alpha)
                )
            }
        }
    }
}
