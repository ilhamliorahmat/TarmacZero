package com.example.ui.hud

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import com.example.game.model.TrackWeather
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Compose camera-lens weather overlay (A+ Lens Subtle).
 * Central 60% of the viewport always stays completely clear; droplets, mist condensation,
 * dust grit, and frost blooms appear delicately along the outer edges and corners only.
 * Zero touch handling and zero per-frame bitmap allocations.
 */
@Composable
fun CameraLensWeatherOverlay(
    weather: TrackWeather,
    speedRatio: Float,
    modifier: Modifier = Modifier
) {
    if (weather == TrackWeather.CLEAR) return

    val transition = rememberInfiniteTransition(label = "lens_weather")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lens_phase"
    )
    val seeds = remember { buildLensSeeds(count = 28) }
    val spd = speedRatio.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("camera_lens_weather_overlay")
    ) {
        val w = size.width
        val h = size.height
        val minDim = min(w, h)
        if (w <= 1f || h <= 1f) return@Canvas

        when (weather) {
            TrackWeather.LIGHT_RAIN, TrackWeather.MONSOON, TrackWeather.NIGHT_RAIN -> {
                val intensity = when (weather) {
                    TrackWeather.MONSOON -> 1.0f
                    TrackWeather.NIGHT_RAIN -> 0.85f
                    else -> 0.65f
                }
                val tint = if (weather == TrackWeather.NIGHT_RAIN) Color(0xFFBBD4F5) else Color(0xFFD5E7FA)
                drawCornerWash(w, h, minDim * 0.34f, tint, alpha = 0.08f * intensity)

                val dropCount = (18 * intensity + 6).toInt().coerceAtMost(seeds.size)
                val slideMult = 0.6f + spd * 1.4f
                for (i in 0 until dropCount) {
                    val s = seeds[i]
                    val leftSide = i % 2 == 0
                    val baseX = if (leftSide) s.edgeU * 0.19f * w else w - s.edgeU * 0.19f * w
                    val rawY = ((s.offsetV + phase * s.speed * slideMult) % 1f)
                    val py = rawY * h
                    val px = baseX + (if (leftSide) -1f else 1f) * rawY * spd * 12f
                    val r = (2.2f + s.size * 3.6f) * (minDim / 720f).coerceIn(0.8f, 1.5f)
                    val edgeFade = (1f - (s.edgeU / 0.95f)).coerceIn(0.25f, 1f)
                    val dropAlpha = (0.16f + 0.16f * intensity) * edgeFade

                    // Delicate sliding trail behind raindrop
                    val trailLen = (14f + spd * 34f) * (0.6f + s.size * 0.6f)
                    val dirX = if (leftSide) -0.18f else 0.18f
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, tint.copy(alpha = dropAlpha * 0.7f)),
                            start = Offset(px - dirX * trailLen, py - trailLen),
                            end = Offset(px, py)
                        ),
                        start = Offset(px - dirX * trailLen, py - trailLen),
                        end = Offset(px, py),
                        strokeWidth = r * 0.85f,
                        cap = StrokeCap.Round
                    )
                    // Translucent beaded droplet + specular highlight
                    drawCircle(
                        color = tint.copy(alpha = dropAlpha * 0.68f),
                        radius = r,
                        center = Offset(px, py)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = dropAlpha * 0.9f),
                        radius = r * 0.34f,
                        center = Offset(px - r * 0.28f, py - r * 0.28f)
                    )
                }
            }
            TrackWeather.MIST, TrackWeather.SEA_SPRAY, TrackWeather.HARBOR_HAZE -> {
                val (color, peak) = when (weather) {
                    TrackWeather.MIST -> Color(0xFFD6E2EE) to 0.17f
                    TrackWeather.SEA_SPRAY -> Color(0xFFD4EFFA) to 0.14f
                    else -> Color(0xFFEADAC2) to 0.14f
                }
                val breathe = 0.88f + 0.12f * sin(phase * Math.PI * 2.0).toFloat()
                drawCornerWash(w, h, minDim * 0.42f, color, alpha = peak * breathe)

                // Ultra-soft drifting wind streaks in upper/lower outer corners only
                for (i in 0 until 8) {
                    val s = seeds[i]
                    val yBand = if (i % 2 == 0) (0.05f + s.offsetV * 0.14f) * h else h - (0.05f + s.offsetV * 0.14f) * h
                    val driftX = ((s.edgeU + phase * (0.4f + s.speed * 0.3f)) % 1.3f - 0.15f) * w
                    val streakHalf = minDim * (0.14f + s.size * 0.12f)
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, color.copy(alpha = peak * 0.65f), Color.Transparent),
                            startX = driftX - streakHalf,
                            endX = driftX + streakHalf
                        ),
                        start = Offset(driftX - streakHalf, yBand),
                        end = Offset(driftX + streakHalf, yBand + (if (i % 2 == 0) 6f else -6f)),
                        strokeWidth = minDim * 0.032f,
                        cap = StrokeCap.Round
                    )
                }
            }
            TrackWeather.DUST_WIND, TrackWeather.SANDSTORM -> {
                val intensity = if (weather == TrackWeather.SANDSTORM) 1.0f else 0.68f
                val dustCol = Color(0xFFDDB074)
                drawCornerWash(w, h, minDim * 0.38f, dustCol, alpha = 0.13f * intensity)

                val speckCount = (14 * intensity + 6).toInt().coerceAtMost(seeds.size)
                for (i in 0 until speckCount) {
                    val s = seeds[i]
                    val leftSide = i % 2 == 0
                    val x = if (leftSide) s.edgeU * 0.21f * w else w - s.edgeU * 0.21f * w
                    val y = ((s.offsetV + sin((phase + s.offsetV) * Math.PI * 2.0).toFloat() * 0.04f + 1f) % 1f) * h
                    val r = (1.6f + s.size * 2.6f) * (minDim / 720f).coerceIn(0.8f, 1.4f)
                    val a = (0.16f + 0.18f * intensity) * (1f - s.edgeU * 0.65f)
                    drawCircle(
                        color = dustCol.copy(alpha = a.coerceIn(0.04f, 0.36f)),
                        radius = r,
                        center = Offset(x, y)
                    )
                    if (i % 3 == 0) {
                        val len = (24f + spd * 36f) * (0.6f + s.size * 0.5f)
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, dustCol.copy(alpha = a * 0.55f), Color.Transparent),
                                startX = x - len * 0.5f,
                                endX = x + len * 0.5f
                            ),
                            start = Offset(x - len * 0.5f, y),
                            end = Offset(x + len * 0.5f, y + 3f),
                            strokeWidth = r * 0.9f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
            TrackWeather.SNOWFALL -> {
                val frostCol = Color(0xFFEAF4FF)
                val pulse = 0.90f + 0.10f * cos(phase * Math.PI * 2.0).toFloat()
                drawCornerWash(w, h, minDim * 0.36f, frostCol, alpha = 0.14f * pulse)
                for (i in 0 until 12) {
                    val s = seeds[i]
                    val leftSide = i % 2 == 0
                    val x = if (leftSide) s.edgeU * 0.18f * w else w - s.edgeU * 0.18f * w
                    val y = ((s.offsetV + phase * (0.25f + s.speed * 0.25f)) % 1f) * h
                    val r = (2.0f + s.size * 3.0f) * (minDim / 720f).coerceIn(0.8f, 1.4f)
                    drawCircle(
                        color = frostCol.copy(alpha = 0.20f * (1f - s.edgeU * 0.5f)),
                        radius = r,
                        center = Offset(x, y)
                    )
                }
            }
            TrackWeather.CLEAR -> Unit
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCornerWash(
    w: Float,
    h: Float,
    radius: Float,
    color: Color,
    alpha: Float
) {
    val corners = arrayOf(
        Offset(0f, 0f),
        Offset(w, 0f),
        Offset(0f, h),
        Offset(w, h)
    )
    for (c in corners) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(color.copy(alpha = alpha), Color.Transparent),
                center = c,
                radius = radius
            ),
            radius = radius,
            center = c
        )
    }
}

private class LensSeed(
    val edgeU: Float,
    val offsetV: Float,
    val size: Float,
    val speed: Float
)

private fun buildLensSeeds(count: Int): List<LensSeed> {
    var s = 0x7A91C3E5
    fun nextF(): Float {
        s = s * 1664525 + 1013904223
        return ((s ushr 8) and 0xFFFFFF) / 16777216f
    }
    return List(count) {
        LensSeed(
            edgeU = nextF(),
            offsetV = nextF(),
            size = nextF(),
            speed = 0.65f + nextF() * 0.85f
        )
    }
}
