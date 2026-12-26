package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.model.AssistantPhase
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DamascusAmber
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.ObsidianVoid
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Futuristic pulsing Damascus-star geometric AI voice orb reacting to live assistant state
 * and microphone RMS audio amplitude.
 */
@Composable
fun SananOrb(
    phase: AssistantPhase,
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 176.dp
) {
    val infinite = rememberInfiniteTransition(label = "sanan_orb")
    val pulse by infinite.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    AssistantPhase.LISTENING, AssistantPhase.SPEAKING -> 650
                    AssistantPhase.THINKING -> 900
                    else -> 2200
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val rotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    AssistantPhase.THINKING -> 5500
                    AssistantPhase.LISTENING, AssistantPhase.SPEAKING -> 8500
                    else -> 24000
                },
                easing = LinearEasing
            )
        ),
        label = "rotation"
    )

    val primaryColor: Color = when (phase) {
        AssistantPhase.LISTENING -> CrimsonLive
        AssistantPhase.SPEAKING -> MintEmerald
        AssistantPhase.THINKING -> AuroraViolet
        AssistantPhase.WAKE_STANDBY -> DamascusAmber
        AssistantPhase.MIC_OFF -> Color(0xFF475569)
        AssistantPhase.ERROR -> CrimsonLive
        AssistantPhase.IDLE -> LuminousCyan
    }
    val secondaryColor: Color = when (phase) {
        AssistantPhase.LISTENING -> DamascusAmber
        AssistantPhase.SPEAKING -> LuminousCyan
        AssistantPhase.THINKING -> LuminousCyan
        AssistantPhase.WAKE_STANDBY -> LuminousCyan
        AssistantPhase.MIC_OFF -> Color(0xFF334155)
        else -> AuroraViolet
    }

    val liveBoost = if (phase == AssistantPhase.LISTENING) rmsLevel * 0.18f else 0f
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true, color = primaryColor),
                onClick = onClick
            )
            .testTag("sanan_voice_orb"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val center = Offset(w / 2f, h / 2f)
            val baseRadius = (minOf(w, h) / 2f) * (0.76f * pulse + liveBoost)

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.28f),
                        secondaryColor.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = minOf(w, h) / 2f
                ),
                radius = minOf(w, h) / 2f,
                center = center
            )

            // Rotating wave ring arcs
            rotate(degrees = rotation, pivot = center) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color.Transparent,
                            primaryColor.copy(alpha = 0.85f),
                            secondaryColor.copy(alpha = 0.7f),
                            Color.Transparent
                        ),
                        center = center
                    ),
                    startAngle = 0f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(center.x - baseRadius * 1.08f, center.y - baseRadius * 1.08f),
                    size = androidx.compose.ui.geometry.Size(baseRadius * 2.16f, baseRadius * 2.16f),
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Counter-rotating subtle Damascus 8-point geometric star
            rotate(degrees = -rotation * 0.45f, pivot = center) {
                val starPath = Path()
                val points = 16
                val outerR = baseRadius * 0.94f
                val innerR = baseRadius * 0.74f
                for (i in 0..points) {
                    val angle = (i * 2.0 * PI / points)
                    val r = if (i % 2 == 0) outerR else innerR
                    val x = center.x + (r * cos(angle)).toFloat()
                    val y = center.y + (r * sin(angle)).toFloat()
                    if (i == 0) starPath.moveTo(x, y) else starPath.lineTo(x, y)
                }
                starPath.close()
                drawPath(
                    path = starPath,
                    color = secondaryColor.copy(alpha = 0.36f),
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }

            // Core glowing sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.95f),
                        secondaryColor.copy(alpha = 0.72f),
                        ObsidianVoid
                    ),
                    center = Offset(center.x - baseRadius * 0.16f, center.y - baseRadius * 0.16f),
                    radius = baseRadius * 0.85f
                ),
                radius = baseRadius * 0.64f,
                center = center
            )

            // Crisp specular rim
            drawCircle(
                color = Color.White.copy(alpha = 0.25f),
                radius = baseRadius * 0.64f,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        val icon = when (phase) {
            AssistantPhase.MIC_OFF -> Icons.Rounded.MicOff
            AssistantPhase.LISTENING -> Icons.Rounded.GraphicEq
            AssistantPhase.SPEAKING -> Icons.Rounded.VolumeUp
            AssistantPhase.THINKING -> Icons.Rounded.Psychology
            else -> Icons.Rounded.Mic
        }
        Icon(
            imageVector = icon,
            contentDescription = phase.labelAr,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(40.dp)
        )
    }
}
