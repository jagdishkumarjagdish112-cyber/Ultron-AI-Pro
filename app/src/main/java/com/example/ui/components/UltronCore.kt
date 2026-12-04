package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.CoreVisualState
import com.example.data.model.VoiceEngineStatus
import com.example.ui.theme.AmberHighlight
import com.example.ui.theme.CoreInnerShadow
import com.example.ui.theme.CrimsonBorder
import com.example.ui.theme.EmberGlow
import com.example.ui.theme.MoltenCore
import com.example.ui.theme.SignalAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun UltronCorePanel(
    coreState: CoreVisualState,
    voiceEngineStatus: VoiceEngineStatus,
    compact: Boolean,
    onStopSpeaking: () -> Unit,
    onCoreTap: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val coreDiameter by animateDpAsState(
        targetValue = if (compact) 112.dp else 196.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "core_diameter"
    )

    val isSpeaking = coreState is CoreVisualState.Speaking
    val statusText = when (coreState) {
        is CoreVisualState.Idle -> stringResource(R.string.core_status_idle)
        is CoreVisualState.Listening -> when {
            coreState.cancelling -> stringResource(R.string.core_status_cancel_hint)
            coreState.pushToTalk -> stringResource(R.string.core_status_listening)
            else -> stringResource(R.string.core_status_listening_tap)
        }
        is CoreVisualState.Thinking -> stringResource(R.string.core_status_thinking)
        is CoreVisualState.Streaming -> stringResource(R.string.core_status_streaming)
        is CoreVisualState.Speaking -> stringResource(R.string.core_status_speaking)
    }

    val statusColor = when {
        coreState is CoreVisualState.Listening && coreState.cancelling -> SignalAmber
        coreState is CoreVisualState.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.secondary
    }

    val coreDescription = stringResource(R.string.cd_ultron_core)

    Column(
        modifier = modifier.padding(
            top = if (compact) 4.dp else 16.dp,
            bottom = if (compact) 6.dp else 12.dp
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val coreClickable = isSpeaking || coreState is CoreVisualState.Idle || coreState is CoreVisualState.Listening
        Box(
            modifier = Modifier
                .size(coreDiameter)
                .clip(CircleShape)
                .semantics { contentDescription = "$coreDescription: $statusText" }
                .then(
                    if (coreClickable) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                if (isSpeaking) onStopSpeaking() else onCoreTap()
                            }
                        )
                    } else {
                        Modifier
                    }
                )
                .testTag("ultron_core_canvas"),
            contentAlignment = Alignment.Center
        ) {
            UltronReactorCanvas(
                coreState = coreState,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.height(if (compact) 4.dp else 12.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (coreState is CoreVisualState.Idle) {
                        MaterialTheme.colorScheme.outline
                    } else if (coreState is CoreVisualState.Listening && coreState.cancelling) {
                        SignalAmber.copy(alpha = 0.7f)
                    } else {
                        CrimsonBorder
                    }
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Canvas(modifier = Modifier.size(6.dp)) {
                        drawCircle(color = statusColor)
                    }
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (coreState is CoreVisualState.Idle) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.testTag("core_status_label")
                    )
                }
            }

            if (!compact) {
                Spacer(modifier = Modifier.width(8.dp))
                VoiceEngineBadge(status = voiceEngineStatus)
            }
        }

        AnimatedVisibility(
            visible = isSpeaking,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.9f)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                onClick = onStopSpeaking,
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .testTag("stop_speaking_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.core_stop_speaking),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
fun VoiceEngineBadge(
    status: VoiceEngineStatus,
    modifier: Modifier = Modifier
) {
    val (label, icon, tint) = when (status) {
        is VoiceEngineStatus.ElevenLabsActive -> Triple(
            stringResource(R.string.voice_engine_elevenlabs),
            Icons.Filled.GraphicEq,
            MaterialTheme.colorScheme.secondary
        )
        is VoiceEngineStatus.FallbackDeviceTts -> Triple(
            stringResource(R.string.voice_engine_device_tts),
            Icons.Outlined.RecordVoiceOver,
            SignalAmber
        )
        is VoiceEngineStatus.Muted -> Triple(
            stringResource(R.string.voice_engine_muted),
            Icons.AutoMirrored.Outlined.VolumeOff,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(
        modifier = modifier.testTag("voice_engine_badge"),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun UltronReactorCanvas(
    coreState: CoreVisualState,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val voidColor = MaterialTheme.colorScheme.background
    val surfaceRingColor = MaterialTheme.colorScheme.outline
    val isCancelling = coreState is CoreVisualState.Listening && coreState.cancelling
    val activeAccent = if (isCancelling) SignalAmber else primaryColor
    val hotAccent = if (isCancelling) SignalAmber else EmberGlow
    val nucleusAccent = if (isCancelling) AmberHighlight else MoltenCore

    val infinite = rememberInfiniteTransition(label = "ultron_core_motion")

    val slowRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slow_rot"
    )

    val fastRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fast_rot"
    )

    val breathe by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    val waveRipple by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ripple"
    )

    val targetEnergy = when (coreState) {
        is CoreVisualState.Idle -> 0.18f + breathe * 0.14f
        is CoreVisualState.Listening -> 0.38f + coreState.rmsLevel * 0.62f
        is CoreVisualState.Thinking -> 0.56f + breathe * 0.24f
        is CoreVisualState.Streaming -> 0.52f + breathe * 0.2f
        is CoreVisualState.Speaking -> 0.42f + coreState.amplitude * 0.58f
    }

    val energy by animateFloatAsState(
        targetValue = targetEnergy,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "core_energy"
    )

    Canvas(modifier = modifier) {
        val diameter = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = diameter / 2f

        // 1. Soft atmospheric radial crimson bloom halo
        val haloAlpha = when (coreState) {
            is CoreVisualState.Speaking -> 0.34f + energy * 0.26f
            is CoreVisualState.Listening -> 0.28f + energy * 0.24f
            is CoreVisualState.Thinking, is CoreVisualState.Streaming -> 0.30f + energy * 0.14f
            is CoreVisualState.Idle -> 0.18f + breathe * 0.10f
        }.coerceIn(0f, 0.7f)

        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to activeAccent.copy(alpha = haloAlpha),
                    0.52f to activeAccent.copy(alpha = haloAlpha * 0.42f),
                    0.78f to activeAccent.copy(alpha = haloAlpha * 0.08f),
                    1.0f to Color.Transparent
                ),
                center = center,
                radius = maxRadius
            ),
            radius = maxRadius,
            center = center
        )

        // 2. Expanding concentric shockwave pulses while speaking or listening
        if (coreState is CoreVisualState.Speaking || coreState is CoreVisualState.Listening) {
            val rippleCount = if (coreState is CoreVisualState.Speaking) 2 else 1
            for (idx in 0 until rippleCount) {
                val p = (waveRipple + idx * 0.5f) % 1f
                val r = maxRadius * (0.44f + p * (0.48f + energy * 0.06f))
                val alpha = (1f - p) * (0.45f * energy)
                drawCircle(
                    color = hotAccent.copy(alpha = alpha.coerceIn(0f, 0.6f)),
                    radius = r,
                    center = center,
                    style = Stroke(width = (1.8f + (1f - p) * 2.2f).dp.toPx())
                )
            }
        }

        // 3. Outer machined charcoal chassis ring
        val outerRingRadius = maxRadius * 0.78f
        drawCircle(
            color = surfaceRingColor.copy(alpha = 0.7f),
            radius = outerRingRadius,
            center = center,
            style = Stroke(width = 1.2.dp.toPx())
        )

        // 4. Segmented tactical rotating arcs
        val arcAngle = when (coreState) {
            is CoreVisualState.Thinking -> fastRotation
            is CoreVisualState.Streaming -> slowRotation * 2f
            is CoreVisualState.Speaking -> slowRotation * 1.5f
            else -> slowRotation
        }
        val arcStroke = (if (coreState is CoreVisualState.Thinking) 3.2f else 2.2f).dp.toPx()
        val arcTopLeft = Offset(center.x - outerRingRadius, center.y - outerRingRadius)
        val arcSize = Size(outerRingRadius * 2f, outerRingRadius * 2f)

        rotate(degrees = arcAngle, pivot = center) {
            for (i in 0 until 4) {
                val startAngle = i * 90f + 12f
                val sweep = if (coreState is CoreVisualState.Thinking) 56f else 48f
                drawArc(
                    color = activeAccent.copy(alpha = 0.45f + energy * 0.45f),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = arcStroke, cap = StrokeCap.Round)
                )
            }
        }

        // 5. Orbital micro-ticks (48 radial ticks)
        val tickInner = maxRadius * 0.62f
        val tickCount = 48
        rotate(degrees = -slowRotation * 0.7f, pivot = center) {
            for (i in 0 until tickCount) {
                val rad = (i * (360f / tickCount)) * (PI / 180.0)
                val major = i % 4 == 0
                val waveBoost = when (coreState) {
                    is CoreVisualState.Listening -> {
                        val harmonic = (sin(i * 0.65 + fastRotation * 0.14) * 0.5 + 0.5).toFloat()
                        harmonic * coreState.rmsLevel * (maxRadius * 0.14f)
                    }
                    is CoreVisualState.Speaking -> {
                        val harmonic = (sin(i * 0.8 - fastRotation * 0.18) * 0.5 + 0.5).toFloat()
                        harmonic * coreState.amplitude * (maxRadius * 0.13f)
                    }
                    is CoreVisualState.Streaming -> {
                        val harmonic = (sin(i * 0.5 + fastRotation * 0.08) * 0.5 + 0.5).toFloat()
                        harmonic * (maxRadius * 0.05f)
                    }
                    else -> 0f
                }
                val baseLen = if (major) maxRadius * 0.075f else maxRadius * 0.038f
                val outerR = tickInner + baseLen + waveBoost
                val start = Offset(
                    x = center.x + (cos(rad) * tickInner).toFloat(),
                    y = center.y + (sin(rad) * tickInner).toFloat()
                )
                val end = Offset(
                    x = center.x + (cos(rad) * outerR).toFloat(),
                    y = center.y + (sin(rad) * outerR).toFloat()
                )
                val tickAlpha = when {
                    coreState is CoreVisualState.Speaking || coreState is CoreVisualState.Listening ->
                        if (major) 0.92f else 0.42f + energy * 0.35f
                    coreState is CoreVisualState.Thinking ->
                        if ((i + (fastRotation / 7.5f).toInt()) % 12 < 3) 0.95f else 0.25f
                    else -> if (major) 0.55f else 0.24f
                }
                drawLine(
                    color = if (major || waveBoost > maxRadius * 0.05f) {
                        hotAccent.copy(alpha = tickAlpha)
                    } else {
                        activeAccent.copy(alpha = tickAlpha)
                    },
                    start = start,
                    end = end,
                    strokeWidth = (if (major) 1.6f else 1.0f).dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // 6. Dark obsidian inner lens disc
        val lensRadius = maxRadius * (0.45f + energy * 0.06f)
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to activeAccent.copy(alpha = 0.40f + energy * 0.45f),
                    0.48f to CoreInnerShadow,
                    0.88f to voidColor,
                    1.0f to activeAccent.copy(alpha = 0.85f)
                ),
                center = center,
                radius = lensRadius
            ),
            radius = lensRadius,
            center = center
        )

        // 7. Bright luminous inner ring
        drawCircle(
            color = hotAccent.copy(alpha = 0.65f + energy * 0.35f),
            radius = lensRadius,
            center = center,
            style = Stroke(width = (2.4f + energy * 1.8f).dp.toPx())
        )

        // 8. Secondary counter-rotating orbital tracer during thinking/streaming
        if (coreState is CoreVisualState.Thinking || coreState is CoreVisualState.Streaming) {
            val tracerR = lensRadius * 0.72f
            val tracerTopLeft = Offset(center.x - tracerR, center.y - tracerR)
            val tracerSize = Size(tracerR * 2f, tracerR * 2f)
            rotate(degrees = -fastRotation * 1.4f, pivot = center) {
                drawArc(
                    color = nucleusAccent.copy(alpha = 0.9f),
                    startAngle = 0f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = tracerTopLeft,
                    size = tracerSize,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = hotAccent.copy(alpha = 0.7f),
                    startAngle = 180f,
                    sweepAngle = 80f,
                    useCenter = false,
                    topLeft = tracerTopLeft,
                    size = tracerSize,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // 9. Hot glowing central aperture ring & molten nucleus
        val apertureRadius = lensRadius * (0.38f + energy * 0.16f)
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to nucleusAccent.copy(alpha = 0.35f + energy * 0.55f),
                    0.55f to activeAccent.copy(alpha = 0.65f + energy * 0.25f),
                    1.0f to Color.Transparent
                ),
                center = center,
                radius = apertureRadius * 1.35f
            ),
            radius = apertureRadius * 1.35f,
            center = center
        )

        drawCircle(
            color = nucleusAccent.copy(alpha = 0.80f + energy * 0.20f),
            radius = apertureRadius * 0.74f,
            center = center,
            style = Stroke(width = (2.2f + energy * 1.6f).dp.toPx())
        )
    }
}
