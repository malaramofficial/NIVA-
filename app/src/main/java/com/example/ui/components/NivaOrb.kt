package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.CompanionPresence
import com.example.ui.theme.NivaCrimson
import com.example.ui.theme.NivaCyan
import com.example.ui.theme.NivaGreen
import com.example.ui.theme.NivaPink
import com.example.ui.theme.NivaViolet
import com.example.ui.theme.NivaVioletDeep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NivaOrb(
    presence: CompanionPresence,
    size: Dp = 132.dp,
    modifier: Modifier = Modifier,
    awaitingReply: Boolean = false
) {
    NivaHologram(
        presence = presence,
        awaitingReply = awaitingReply,
        size = size,
        modifier = modifier
    )
}

@Composable
fun NivaHologram(
    presence: CompanionPresence,
    awaitingReply: Boolean = false,
    size: Dp = 136.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "niva_hologram")

    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (presence) {
                    CompanionPresence.LISTENING -> 780
                    CompanionPresence.SPEAKING -> 840
                    CompanionPresence.THINKING -> 1050
                    CompanionPresence.PROACTIVE -> 1150
                    CompanionPresence.PRESENT -> if (awaitingReply) 980 else 2800
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "holo_pulse"
    )

    val floatPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_float"
    )

    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (presence) {
                    CompanionPresence.THINKING -> 5500
                    CompanionPresence.SPEAKING, CompanionPresence.LISTENING -> 8500
                    else -> 14000
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_orbit"
    )

    val scanPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_scan"
    )

    val blinkCycle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_blink"
    )

    val wavePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_wave"
    )

    val primaryGlow = when {
        presence == CompanionPresence.LISTENING -> NivaPink
        presence == CompanionPresence.SPEAKING -> NivaGreen
        presence == CompanionPresence.THINKING -> NivaCyan
        presence == CompanionPresence.PROACTIVE -> NivaCyan
        awaitingReply -> NivaPink
        else -> NivaViolet
    }
    val secondaryGlow = when (presence) {
        CompanionPresence.LISTENING -> NivaCyan
        CompanionPresence.SPEAKING -> NivaCyan
        CompanionPresence.PROACTIVE -> NivaGreen
        else -> NivaCyan
    }

    val conePath = remember { Path() }
    val particleSeeds = remember { floatArrayOf(0.18f, 0.34f, 0.52f, 0.71f, 0.87f) }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        val pedestalCenterY = h * 0.89f
        val pedestalWidth = w * 0.62f
        val pedestalHeight = h * 0.11f

        val floatDelta = sin(floatPhase) * (h * 0.025f)
        val coreCenter = Offset(w * 0.5f, h * 0.43f + floatDelta)
        val coreRadius = minOf(w, h) * 0.255f * pulse

        // 1. Upward Holographic Projection Cone
        conePath.reset()
        conePath.moveTo(w * 0.5f - pedestalWidth * 0.34f, pedestalCenterY)
        conePath.lineTo(w * 0.5f + pedestalWidth * 0.34f, pedestalCenterY)
        conePath.lineTo(w * 0.5f + coreRadius * 1.65f, h * 0.14f)
        conePath.lineTo(w * 0.5f - coreRadius * 1.65f, h * 0.14f)
        conePath.close()
        drawPath(
            path = conePath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    secondaryGlow.copy(alpha = 0.08f),
                    primaryGlow.copy(alpha = 0.18f),
                    secondaryGlow.copy(alpha = 0.28f)
                ),
                startY = h * 0.12f,
                endY = pedestalCenterY
            )
        )

        // 2. Holographic Emitter Pedestal Rings
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondaryGlow.copy(alpha = 0.55f),
                    primaryGlow.copy(alpha = 0.22f),
                    Color.Transparent
                ),
                center = Offset(w * 0.5f, pedestalCenterY),
                radius = pedestalWidth * 0.72f
            ),
            topLeft = Offset(w * 0.5f - pedestalWidth * 0.65f, pedestalCenterY - pedestalHeight * 0.9f),
            size = Size(pedestalWidth * 1.3f, pedestalHeight * 1.8f)
        )
        drawOval(
            color = secondaryGlow.copy(alpha = 0.85f),
            topLeft = Offset(w * 0.5f - pedestalWidth * 0.46f, pedestalCenterY - pedestalHeight * 0.45f),
            size = Size(pedestalWidth * 0.92f, pedestalHeight * 0.9f),
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawOval(
            color = primaryGlow.copy(alpha = 0.55f),
            topLeft = Offset(w * 0.5f - pedestalWidth * 0.28f, pedestalCenterY - pedestalHeight * 0.26f),
            size = Size(pedestalWidth * 0.56f, pedestalHeight * 0.52f),
            style = Stroke(width = 1.2.dp.toPx())
        )

        // 3. Rising Holo Micro-Particles inside projection cone
        particleSeeds.forEachIndexed { idx, seed ->
            val progress = (scanPhase + seed) % 1f
            val py = pedestalCenterY - progress * (pedestalCenterY - h * 0.16f)
            val spread = (idx - 2) * (w * 0.085f) * (0.55f + progress * 0.55f)
            val px = w * 0.5f + spread + sin(floatPhase + idx) * (w * 0.015f)
            val alpha = (1f - abs(progress - 0.5f) * 2f).coerceIn(0f, 1f) * 0.65f
            drawCircle(
                color = if (idx % 2 == 0) secondaryGlow.copy(alpha = alpha) else primaryGlow.copy(alpha = alpha),
                radius = (1.6 + (idx % 2) * 0.8).dp.toPx(),
                center = Offset(px, py)
            )
        }

        // 4. Outer Volumetric Holo Aura
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryGlow.copy(alpha = 0.38f),
                    secondaryGlow.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = coreCenter,
                radius = coreRadius * 1.9f
            ),
            radius = coreRadius * 1.9f,
            center = coreCenter
        )

        // 5. Segmented HUD Radar Rings & Degree Ticks
        val outerTickRadius = coreRadius * 1.56f
        val tickCount = 36
        for (i in 0 until tickCount) {
            val angleRad = ((i * (360f / tickCount)) + orbitAngle * 0.35f) * (PI / 180.0)
            val isMajor = i % 3 == 0
            val innerR = outerTickRadius - if (isMajor) 4.dp.toPx() else 2.dp.toPx()
            val start = Offset(
                coreCenter.x + (cos(angleRad) * innerR).toFloat(),
                coreCenter.y + (sin(angleRad) * innerR).toFloat()
            )
            val end = Offset(
                coreCenter.x + (cos(angleRad) * outerTickRadius).toFloat(),
                coreCenter.y + (sin(angleRad) * outerTickRadius).toFloat()
            )
            drawLine(
                color = if (isMajor) secondaryGlow.copy(alpha = 0.50f) else primaryGlow.copy(alpha = 0.24f),
                start = start,
                end = end,
                strokeWidth = if (isMajor) 1.4.dp.toPx() else 0.9.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        val hudArcColor = if (presence == CompanionPresence.THINKING || presence == CompanionPresence.LISTENING) {
            NivaCrimson
        } else {
            secondaryGlow
        }
        val segRadiusOuter = coreRadius * 1.42f
        val segTopLeftOuter = Offset(coreCenter.x - segRadiusOuter, coreCenter.y - segRadiusOuter)
        val segSizeOuter = Size(segRadiusOuter * 2f, segRadiusOuter * 2f)
        for (seg in 0 until 3) {
            drawArc(
                color = hudArcColor.copy(alpha = 0.62f),
                startAngle = orbitAngle + seg * 120f,
                sweepAngle = 72f,
                useCenter = false,
                topLeft = segTopLeftOuter,
                size = segSizeOuter,
                style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        val segRadiusInner = coreRadius * 1.24f
        val segTopLeftInner = Offset(coreCenter.x - segRadiusInner, coreCenter.y - segRadiusInner)
        val segSizeInner = Size(segRadiusInner * 2f, segRadiusInner * 2f)
        for (seg in 0 until 4) {
            drawArc(
                color = primaryGlow.copy(alpha = 0.52f),
                startAngle = -orbitAngle * 1.35f + seg * 90f,
                sweepAngle = 52f,
                useCenter = false,
                topLeft = segTopLeftInner,
                size = segSizeInner,
                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        rotate(degrees = orbitAngle - 24f, pivot = coreCenter) {
            drawOval(
                color = secondaryGlow.copy(alpha = 0.34f),
                topLeft = Offset(coreCenter.x - coreRadius * 1.38f, coreCenter.y - coreRadius * 0.64f),
                size = Size(coreRadius * 2.76f, coreRadius * 1.28f),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }
        rotate(degrees = -orbitAngle + 28f, pivot = coreCenter) {
            drawOval(
                color = primaryGlow.copy(alpha = 0.28f),
                topLeft = Offset(coreCenter.x - coreRadius * 1.50f, coreCenter.y - coreRadius * 0.74f),
                size = Size(coreRadius * 3.00f, coreRadius * 1.48f),
                style = Stroke(width = 1.0.dp.toPx())
            )
        }

        // 6. Central Iridescent Hologram Core Sphere
        val highlight = Offset(coreCenter.x - coreRadius * 0.32f, coreCenter.y - coreRadius * 0.34f)
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFFE2FEFF),
                    0.22f to secondaryGlow.copy(alpha = 0.92f),
                    0.56f to primaryGlow.copy(alpha = 0.85f),
                    0.85f to NivaVioletDeep.copy(alpha = 0.88f),
                    1.0f to Color(0xCC110B28)
                ),
                center = highlight,
                radius = coreRadius * 1.45f
            ),
            radius = coreRadius,
            center = coreCenter
        )
        drawCircle(
            color = secondaryGlow.copy(alpha = 0.68f),
            radius = coreRadius,
            center = coreCenter,
            style = Stroke(width = 1.4.dp.toPx())
        )

        // 7. Holographic Scanline sweep across the core
        val scanY = coreCenter.y - coreRadius + (scanPhase * coreRadius * 2f)
        val dy = abs(scanY - coreCenter.y)
        if (dy < coreRadius * 0.94f) {
            val halfChord = kotlin.math.sqrt((coreRadius * coreRadius - dy * dy).coerceAtLeast(0f)) * 0.9f
            drawLine(
                color = Color.White.copy(alpha = 0.30f),
                start = Offset(coreCenter.x - halfChord, scanY),
                end = Offset(coreCenter.x + halfChord, scanY),
                strokeWidth = 1.2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // 8. Living Expressive AI Eyes (with subtle natural blink)
        val isBlinking = blinkCycle in 0.90f..0.96f
        val eyeOffsetX = coreRadius * 0.33f
        val eyeOffsetY = coreCenter.y - coreRadius * 0.10f
        val eyeWidth = coreRadius * 0.16f
        val eyeHeight = if (isBlinking) {
            coreRadius * 0.04f
        } else {
            when {
                presence == CompanionPresence.LISTENING || awaitingReply -> coreRadius * 0.25f
                presence == CompanionPresence.THINKING -> coreRadius * 0.15f
                else -> coreRadius * 0.21f
            }
        }
        val eyeShiftX = if (presence == CompanionPresence.THINKING) {
            sin(floatPhase * 2f) * coreRadius * 0.08f
        } else {
            0f
        }
        val eyeColor = Color(0xFFF3FEFF)

        drawRoundRect(
            color = eyeColor,
            topLeft = Offset(coreCenter.x - eyeOffsetX - eyeWidth / 2f + eyeShiftX, eyeOffsetY - eyeHeight / 2f),
            size = Size(eyeWidth, eyeHeight),
            cornerRadius = CornerRadius(eyeWidth / 2f, eyeWidth / 2f)
        )
        drawRoundRect(
            color = eyeColor,
            topLeft = Offset(coreCenter.x + eyeOffsetX - eyeWidth / 2f + eyeShiftX, eyeOffsetY - eyeHeight / 2f),
            size = Size(eyeWidth, eyeHeight),
            cornerRadius = CornerRadius(eyeWidth / 2f, eyeWidth / 2f)
        )

        // 9. Harmonic Voice / Resonance Waveform Bars
        val barCount = 5
        val barSpacing = coreRadius * 0.18f
        val barWidth = (coreRadius * 0.09f).coerceAtLeast(2.dp.toPx())
        val waveBaseY = coreCenter.y + coreRadius * 0.34f
        val activeVoiceAmplitude = when {
            presence == CompanionPresence.SPEAKING -> 1.0f
            presence == CompanionPresence.LISTENING -> 0.85f
            presence == CompanionPresence.PROACTIVE -> 0.68f
            awaitingReply -> 0.55f
            presence == CompanionPresence.THINKING -> 0.42f
            else -> 0.22f
        }
        val startX = coreCenter.x - ((barCount - 1) * barSpacing) / 2f
        for (i in 0 until barCount) {
            val wave = (sin(wavePhase + i * 1.15f) + 1f) * 0.5f
            val centerFactor = 1f - (abs(i - 2) * 0.2f)
            val barHeight = (coreRadius * 0.10f + coreRadius * 0.24f * wave * activeVoiceAmplitude * centerFactor)
                .coerceAtLeast(2.dp.toPx())
            val bx = startX + i * barSpacing
            drawLine(
                color = Color(0xFFEAFDFF).copy(alpha = 0.88f),
                start = Offset(bx, waveBaseY - barHeight / 2f),
                end = Offset(bx, waveBaseY + barHeight / 2f),
                strokeWidth = barWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun NivaMiniOrb(
    isBusy: Boolean = false,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "mini_orb")
    val glowAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isBusy) 800 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mini_glow"
    )

    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension * 0.4f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(NivaViolet.copy(alpha = glowAlpha), Color.Transparent),
                center = center,
                radius = radius * 1.35f
            ),
            radius = radius * 1.35f,
            center = center
        )
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFFC5FCFF),
                    0.28f to NivaCyan,
                    0.65f to NivaViolet,
                    1.0f to Color(0xFF251746)
                ),
                center = Offset(center.x - radius * 0.3f, center.y - radius * 0.32f),
                radius = radius * 1.35f
            ),
            radius = radius,
            center = center
        )
    }
}
