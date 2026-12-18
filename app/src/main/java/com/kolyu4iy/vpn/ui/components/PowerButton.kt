package com.kolyu4iy.vpn.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kolyu4iy.vpn.ui.theme.Amber
import com.kolyu4iy.vpn.ui.theme.Ink
import com.kolyu4iy.vpn.ui.theme.Lime
import com.kolyu4iy.vpn.ui.theme.Rose
import com.kolyu4iy.vpn.ui.theme.Sky
import com.kolyu4iy.vpn.ui.theme.Teal
import kotlin.math.cos
import kotlin.math.sin

/**
 * The big custom power control: a glowing glass disc surrounded by a tick-marked ring.
 * Connected: lime/teal fill with a slow orbit and pulsing halo. Busy: three rotating arcs.
 * [degraded]: the tunnel is up (tap disconnects) but traffic through it is not confirmed, so the
 * button turns amber instead of claiming the lime "protected" look.
 */
@Composable
fun PowerButton(
    connected: Boolean,
    busy: Boolean,
    error: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 236.dp,
    degraded: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f),
        label = "powerPress",
    )

    val infinite = rememberInfiniteTransition(label = "power")
    val rotation by infinite.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing)),
        label = "arcRotation",
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.55f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glowPulse",
    )
    val spin by infinite.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(10000, easing = LinearEasing)),
        label = "ringSpin",
    )

    val accent = when {
        connected && degraded -> Amber
        connected -> Lime
        busy -> Teal
        error -> Rose
        else -> Sky
    }
    val discColors = if (degraded) listOf(Amber, Color(0xFFB45309), Amber) else listOf(Lime, Teal, Lime)
    val ringColors = if (degraded) listOf(Amber, Color(0xFFFFE0A3), Amber) else listOf(Lime, Teal, Lime)

    Box(
        modifier = modifier
            .size(buttonSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = size.minDimension / 2f

            // 1. Soft outer glow, brighter and breathing while connected.
            val glow = when {
                connected -> 0.34f * pulse
                busy -> 0.20f + 0.10f * pulse
                error -> 0.22f
                else -> 0.10f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = glow), accent.copy(alpha = glow * 0.30f), Color.Transparent),
                    center = c,
                    radius = r,
                ),
                radius = r,
                center = c,
            )

            // 2. Glass disc.
            val bodyR = r * 0.75f
            if (connected) {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = discColors,
                        start = Offset(c.x - r, c.y - r),
                        end = Offset(c.x + r, c.y + r),
                    ),
                    radius = bodyR,
                    center = c,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(c.x - bodyR * 0.35f, c.y - bodyR * 0.45f),
                        radius = bodyR * 1.15f,
                    ),
                    radius = bodyR,
                    center = c,
                )
                drawCircle(
                    color = Ink.copy(alpha = 0.12f),
                    radius = bodyR - 2.dp.toPx(),
                    center = c,
                    style = Stroke(width = 2.dp.toPx()),
                )
            } else {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF1C2C4C), Color(0xFF0A1224)),
                        start = Offset(c.x - r, c.y - r),
                        end = Offset(c.x + r, c.y + r),
                    ),
                    radius = bodyR,
                    center = c,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(c.x - bodyR * 0.3f, c.y - bodyR * 0.45f),
                        radius = bodyR * 1.3f,
                    ),
                    radius = bodyR,
                    center = c,
                )
                drawCircle(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.05f))
                    ),
                    radius = bodyR,
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            // 3. Ring track and tick marks.
            val ringR = r * 0.89f
            drawCircle(
                color = Color.White.copy(alpha = 0.07f),
                radius = ringR,
                center = c,
                style = Stroke(width = 1.5.dp.toPx()),
            )
            val tickCount = 60
            for (i in 0 until tickCount) {
                val angle = Math.toRadians(i * 360.0 / tickCount)
                val longTick = i % 5 == 0
                val inner = ringR - (if (longTick) 9.dp.toPx() else 5.dp.toPx())
                val outer = ringR - 2.5.dp.toPx()
                val dx = cos(angle).toFloat()
                val dy = sin(angle).toFloat()
                drawLine(
                    color = if (connected) accent.copy(alpha = 0.22f + 0.25f * pulse) else Color.White.copy(alpha = 0.13f),
                    start = Offset(c.x + dx * inner, c.y + dy * inner),
                    end = Offset(c.x + dx * outer, c.y + dy * outer),
                    strokeWidth = if (longTick) 1.8.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // 4. Active ring states.
            if (busy) {
                val arcTopLeft = Offset(c.x - ringR, c.y - ringR)
                val arcSize = Size(ringR * 2, ringR * 2)
                rotate(rotation) {
                    drawArc(
                        color = accent, startAngle = -90f, sweepAngle = 70f, useCenter = false,
                        topLeft = arcTopLeft, size = arcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = accent.copy(alpha = 0.55f), startAngle = 40f, sweepAngle = 50f, useCenter = false,
                        topLeft = arcTopLeft, size = arcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = accent.copy(alpha = 0.28f), startAngle = 150f, sweepAngle = 40f, useCenter = false,
                        topLeft = arcTopLeft, size = arcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
            if (connected) {
                rotate(spin) {
                    drawArc(
                        brush = Brush.sweepGradient(ringColors, center = c),
                        startAngle = -90f, sweepAngle = 360f, useCenter = false,
                        topLeft = Offset(c.x - ringR, c.y - ringR),
                        size = Size(ringR * 2, ringR * 2),
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                // Bright knob riding on the ring.
                val knobAngle = Math.toRadians(spin - 90.0)
                drawCircle(
                    color = Color.White,
                    radius = 4.dp.toPx(),
                    center = Offset(c.x + cos(knobAngle).toFloat() * ringR, c.y + sin(knobAngle).toFloat() * ringR),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.45f),
                    radius = 8.dp.toPx(),
                    center = Offset(c.x + cos(knobAngle).toFloat() * ringR, c.y + sin(knobAngle).toFloat() * ringR),
                )
            }
        }

        Icon(
            imageVector = Icons.Rounded.PowerSettingsNew,
            contentDescription = if (connected) "Отключить VPN" else "Подключить VPN",
            tint = if (connected) Ink else accent,
            modifier = Modifier.size(buttonSize * 0.30f),
        )
    }
}
