package com.myuntis.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.myuntis.app.domain.model.SeasonTheme
import com.myuntis.app.domain.model.WeatherCondition
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class AmbientParticle(
    val xFrac: Float,
    val yFrac: Float,
    val speed: Float,
    val size: Float,
    val swayPhase: Float,
    val swayAmp: Float,
    val alpha: Float,
    val colorVariant: Int
)

private enum class EffectMode {
    NONE,
    SNOW,
    RAIN,
    STORM,
    FOG_OR_CLOUD,
    SUN_MOTE,
    STARRY_NIGHT,
    CHRISTMAS_LIGHTS,
    EASTER_PETALS,
    AUTUMN_LEAVES
}

/**
 * Pointer-transparent ambient Canvas effect driven by active weather or seasonal personalization.
 */
@Composable
fun PersonalizationBackdrop(
    weatherCondition: WeatherCondition?,
    weatherIsDay: Boolean,
    seasonTheme: SeasonTheme?,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val mode = remember(weatherCondition, weatherIsDay, seasonTheme) {
        when (weatherCondition) {
            WeatherCondition.SNOW -> EffectMode.SNOW
            WeatherCondition.STORM -> EffectMode.STORM
            WeatherCondition.RAIN -> EffectMode.RAIN
            WeatherCondition.FOG, WeatherCondition.CLOUDY -> EffectMode.FOG_OR_CLOUD
            WeatherCondition.CLEAR -> if (weatherIsDay) EffectMode.SUN_MOTE else EffectMode.STARRY_NIGHT
            null -> when (seasonTheme) {
                SeasonTheme.CHRISTMAS -> EffectMode.CHRISTMAS_LIGHTS
                SeasonTheme.EASTER, SeasonTheme.SPRING -> EffectMode.EASTER_PETALS
                SeasonTheme.SUMMER_CHILL -> EffectMode.SUN_MOTE
                SeasonTheme.AUTUMN -> EffectMode.AUTUMN_LEAVES
                SeasonTheme.WINTER -> EffectMode.SNOW
                null -> EffectMode.NONE
            }
        }
    }

    if (mode == EffectMode.NONE) return

    val particleCount = when (mode) {
        EffectMode.RAIN, EffectMode.STORM -> 68
        EffectMode.SNOW -> 55
        EffectMode.CHRISTMAS_LIGHTS -> 36
        EffectMode.EASTER_PETALS, EffectMode.AUTUMN_LEAVES -> 24
        EffectMode.STARRY_NIGHT -> 34
        EffectMode.SUN_MOTE -> 22
        EffectMode.FOG_OR_CLOUD -> 10
        EffectMode.NONE -> 0
    }

    val particles = remember(mode, particleCount) {
        val rng = Random(mode.ordinal * 997 + 17)
        List(particleCount) { idx ->
            AmbientParticle(
                xFrac = rng.nextFloat(),
                yFrac = rng.nextFloat(),
                speed = when (mode) {
                    EffectMode.RAIN, EffectMode.STORM -> 0.55f + rng.nextFloat() * 0.45f
                    EffectMode.SNOW -> 0.06f + rng.nextFloat() * 0.08f
                    EffectMode.EASTER_PETALS, EffectMode.AUTUMN_LEAVES -> 0.05f + rng.nextFloat() * 0.06f
                    EffectMode.CHRISTMAS_LIGHTS -> 0.03f + rng.nextFloat() * 0.04f
                    EffectMode.SUN_MOTE -> 0.02f + rng.nextFloat() * 0.03f
                    EffectMode.STARRY_NIGHT -> 0.4f + rng.nextFloat() * 0.8f
                    EffectMode.FOG_OR_CLOUD -> 0.015f + rng.nextFloat() * 0.02f
                    EffectMode.NONE -> 0f
                },
                size = rng.nextFloat(),
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                swayAmp = 0.012f + rng.nextFloat() * 0.025f,
                alpha = 0.35f + rng.nextFloat() * 0.45f,
                colorVariant = idx % 4
            )
        }
    }

    var timeSec by remember(mode) { mutableFloatStateOf(0f) }
    LaunchedEffect(mode) {
        var startNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (startNs == 0L) startNs = frameNs
                timeSec = (frameNs - startNs) / 1_000_000_000f
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Subtle atmospheric corner tint
        when {
            mode == EffectMode.SUN_MOTE || seasonTheme == SeasonTheme.SUMMER_CHILL -> {
                val glowColor = if (isDarkTheme) Color(0xFFFFB74D).copy(alpha = 0.12f)
                else Color(0xFFFFCA28).copy(alpha = 0.18f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = Offset(w * 0.88f, h * 0.08f),
                        radius = w * 0.72f
                    ),
                    center = Offset(w * 0.88f, h * 0.08f),
                    radius = w * 0.72f
                )
            }
            seasonTheme == SeasonTheme.CHRISTMAS -> {
                val topGlow = if (isDarkTheme) Color(0xFFFFD54F).copy(alpha = 0.08f)
                else Color(0xFF2E7D32).copy(alpha = 0.08f)
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(topGlow, Color.Transparent),
                        startY = 0f,
                        endY = h * 0.35f
                    )
                )
            }
            mode == EffectMode.STORM -> {
                val flash = (sin(timeSec * 2.1f) * sin(timeSec * 5.7f)).let { v ->
                    if (v > 0.92f) (v - 0.92f) * 1.4f else 0f
                }
                if (flash > 0f) {
                    drawRect(Color(0xFFBBDEFB).copy(alpha = flash.coerceAtMost(0.14f)))
                }
            }
        }

        when (mode) {
            EffectMode.SNOW -> {
                val flakeBase = if (isDarkTheme) Color(0xFFE3F2FD) else Color(0xFF64B5F6)
                val coreWhite = Color.White
                particles.forEach { p ->
                    val y = ((p.yFrac + timeSec * p.speed) % 1.08f) - 0.04f
                    val x = ((p.xFrac + sin(timeSec * 1.1f + p.swayPhase) * p.swayAmp) % 1f + 1f) % 1f
                    val radius = (2.2f + p.size * 3.8f).dp.toPx()
                    val pos = Offset(x * w, y * h)
                    drawCircle(
                        color = flakeBase.copy(alpha = p.alpha * (if (isDarkTheme) 0.52f else 0.45f)),
                        radius = radius,
                        center = pos
                    )
                    if (p.size > 0.4f) {
                        drawCircle(
                            color = coreWhite.copy(alpha = p.alpha * 0.65f),
                            radius = radius * 0.55f,
                            center = pos
                        )
                    }
                }
            }

            EffectMode.RAIN, EffectMode.STORM -> {
                val dropColor = if (isDarkTheme) Color(0xFF81D4FA) else Color(0xFF3F7CAC)
                val dropLen = (14f + (if (mode == EffectMode.STORM) 8f else 0f)).dp.toPx()
                val windShift = if (mode == EffectMode.STORM) -0.22f else -0.10f
                particles.forEach { p ->
                    val y = ((p.yFrac + timeSec * p.speed) % 1.12f) - 0.06f
                    val x = ((p.xFrac + timeSec * p.speed * windShift) % 1f + 1f) % 1f
                    val start = Offset(x * w, y * h)
                    val end = Offset(start.x + dropLen * windShift, start.y + dropLen)
                    drawLine(
                        color = dropColor.copy(alpha = p.alpha * (if (isDarkTheme) 0.38f else 0.32f)),
                        start = start,
                        end = end,
                        strokeWidth = (1.1f + p.size * 0.9f).dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            EffectMode.FOG_OR_CLOUD -> {
                val mistColor = if (isDarkTheme) Color(0xFFCFD8DC) else Color(0xFF78909C)
                particles.forEach { p ->
                    val x = ((p.xFrac + timeSec * p.speed) % 1.4f) - 0.2f
                    val y = 0.08f + p.yFrac * 0.55f
                    val r = (90f + p.size * 120f).dp.toPx()
                    val center = Offset(x * w, y * h)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                mistColor.copy(alpha = if (isDarkTheme) 0.09f else 0.11f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = r
                        ),
                        radius = r,
                        center = center
                    )
                }
            }

            EffectMode.SUN_MOTE -> {
                val moteColor = if (isDarkTheme) Color(0xFFFFD54F) else Color(0xFFFFB300)
                particles.forEach { p ->
                    val y = ((p.yFrac - timeSec * p.speed) % 1f + 1f) % 1f
                    val x = ((p.xFrac + cos(timeSec * 0.7f + p.swayPhase) * p.swayAmp) % 1f + 1f) % 1f
                    val pulse = 0.5f + 0.5f * sin(timeSec * 1.6f + p.swayPhase)
                    val radius = (2.5f + p.size * 5.0f).dp.toPx()
                    drawCircle(
                        color = moteColor.copy(alpha = p.alpha * 0.28f * pulse),
                        radius = radius,
                        center = Offset(x * w, y * h)
                    )
                }
            }

            EffectMode.STARRY_NIGHT -> {
                val starColor = if (isDarkTheme) Color(0xFFE8EAF6) else Color(0xFF5C6BC0)
                particles.forEach { p ->
                    val twinkle = 0.25f + 0.75f * (0.5f + 0.5f * sin(timeSec * p.speed * 2f + p.swayPhase))
                    val radius = (1.3f + p.size * 2.2f).dp.toPx()
                    drawCircle(
                        color = starColor.copy(alpha = p.alpha * twinkle * (if (isDarkTheme) 0.55f else 0.25f)),
                        radius = radius,
                        center = Offset(p.xFrac * w, (0.04f + p.yFrac * 0.65f) * h)
                    )
                }
            }

            EffectMode.CHRISTMAS_LIGHTS -> {
                val snowColor = if (isDarkTheme) Color(0xFFE3F2FD) else Color(0xFF81D4FA)
                val goldColor = Color(0xFFFFD54F)
                val hollyColor = Color(0xFF66BB6A)
                val berryColor = Color(0xFFEF5350)
                particles.forEach { p ->
                    val y = ((p.yFrac + timeSec * p.speed) % 1.08f) - 0.04f
                    val x = ((p.xFrac + sin(timeSec * 0.9f + p.swayPhase) * p.swayAmp) % 1f + 1f) % 1f
                    val twinkle = 0.55f + 0.45f * sin(timeSec * 2.2f + p.swayPhase)
                    val color = when (p.colorVariant) {
                        0 -> goldColor
                        1 -> hollyColor
                        2 -> berryColor
                        else -> snowColor
                    }
                    val radius = (2.0f + p.size * 3.0f).dp.toPx()
                    drawCircle(
                        color = color.copy(alpha = p.alpha * twinkle * (if (isDarkTheme) 0.45f else 0.35f)),
                        radius = radius,
                        center = Offset(x * w, y * h)
                    )
                }
            }

            EffectMode.EASTER_PETALS -> {
                val palette = listOf(
                    Color(0xFFF48FB1), // blossom pink
                    Color(0xFFCE93D8), // lavender
                    Color(0xFFA5D6A7), // mint green
                    Color(0xFFFFE082)  // buttercup
                )
                particles.forEach { p ->
                    val y = ((p.yFrac + timeSec * p.speed) % 1.08f) - 0.04f
                    val x = ((p.xFrac + sin(timeSec * 1.3f + p.swayPhase) * p.swayAmp * 1.3f) % 1f + 1f) % 1f
                    val center = Offset(x * w, y * h)
                    val petalSize = (4f + p.size * 4f).dp.toPx()
                    val color = palette[p.colorVariant].copy(alpha = p.alpha * (if (isDarkTheme) 0.36f else 0.42f))
                    rotate(degrees = (timeSec * 40f + p.swayPhase * 50f) % 360f, pivot = center) {
                        drawOval(
                            color = color,
                            topLeft = Offset(center.x - petalSize, center.y - petalSize * 0.55f),
                            size = androidx.compose.ui.geometry.Size(petalSize * 2f, petalSize * 1.1f)
                        )
                    }
                }
            }

            EffectMode.AUTUMN_LEAVES -> {
                val palette = listOf(
                    Color(0xFFE65100),
                    Color(0xFFF9A825),
                    Color(0xFFBF360C),
                    Color(0xFF8D6E63)
                )
                particles.forEach { p ->
                    val y = ((p.yFrac + timeSec * p.speed) % 1.08f) - 0.04f
                    val x = ((p.xFrac + sin(timeSec * 1.1f + p.swayPhase) * p.swayAmp * 1.5f) % 1f + 1f) % 1f
                    val center = Offset(x * w, y * h)
                    val leafSize = (4.5f + p.size * 4.5f).dp.toPx()
                    val color = palette[p.colorVariant].copy(alpha = p.alpha * (if (isDarkTheme) 0.35f else 0.34f))
                    rotate(degrees = (timeSec * 35f + p.swayPhase * 60f) % 360f, pivot = center) {
                        val path = Path().apply {
                            moveTo(center.x, center.y - leafSize)
                            lineTo(center.x + leafSize * 0.7f, center.y)
                            lineTo(center.x, center.y + leafSize)
                            lineTo(center.x - leafSize * 0.7f, center.y)
                            close()
                        }
                        drawPath(path, color = color)
                    }
                }
            }

            EffectMode.NONE -> Unit
        }
    }
}
