package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.model.EngineState
import com.example.ui.BenchmarkUiState
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.EmeraldReady
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class CoreState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
}

/**
 * Deterministically maps BenchmarkUiState to the central CognitiveOrb state:
 * STT listening -> LISTENING
 * Model loading / generating / PC streaming -> THINKING
 * TTS speaking -> SPEAKING
 * Otherwise -> IDLE
 */
fun resolveCoreState(uiState: BenchmarkUiState): CoreState = when {
    uiState.sttState.isListening -> CoreState.LISTENING
    uiState.engineState is EngineState.Loading ||
        uiState.engineState is EngineState.Generating ||
        uiState.pcState.isStreaming -> CoreState.THINKING
    uiState.ttsState.isSpeaking -> CoreState.SPEAKING
    else -> CoreState.IDLE
}

/**
 * Maps Vosk/Android STT RMS dB value (roughly -2..12 dB) into a smooth 0..1 level.
 */
fun normalizeRmsToAudioLevel(rmsDb: Float): Float {
    if (rmsDb <= 0f) return 0f
    return ((rmsDb + 2f) / 14f).coerceIn(0f, 1f)
}

private const val ORB_SEGMENTS = 72
private const val TWO_PI = (2.0 * PI).toFloat()

/**
 * Lightweight procedural liquid-glass cognitive orb bounded strictly to 220.dp x 220.dp.
 * Uses only 2-3 smooth harmonic waves, radial gradients, and cached Path buffers
 * with zero RenderEffect/blur and zero per-frame allocations.
 */
@Composable
fun CognitiveOrb(
    state: CoreState,
    audioLevel: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val clampedAudio = audioLevel.coerceIn(0f, 1f)

    val stateScale by animateFloatAsState(
        targetValue = when (state) {
            CoreState.IDLE -> 1.0f
            CoreState.LISTENING -> 1.06f + (clampedAudio * 0.05f)
            CoreState.THINKING -> 0.94f
            CoreState.SPEAKING -> 1.02f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "orb_scale",
    )

    val primaryGlow by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFF70D8EE)
            CoreState.LISTENING -> BioluminescentCyan
            CoreState.THINKING -> AmberWarmup
            CoreState.SPEAKING -> EmeraldReady
        },
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "orb_primary_glow",
    )

    val secondaryGlow by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFFD5E9F2)
            CoreState.LISTENING -> Color(0xFF7EE8FF)
            CoreState.THINKING -> Color(0xFFFFF4D2)
            CoreState.SPEAKING -> BioluminescentCyan
        },
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "orb_secondary_glow",
    )

    val coreTint by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFF0A1D26)
            CoreState.LISTENING -> Color(0xFF082A38)
            CoreState.THINKING -> Color(0xFF2B1C06)
            CoreState.SPEAKING -> Color(0xFF062C28)
        },
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "orb_core_tint",
    )

    val rimWarmAccent by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFFC8BEB2)
            CoreState.LISTENING -> Color(0xFF56D7FF)
            CoreState.THINKING -> Color(0xFFFFD166)
            CoreState.SPEAKING -> Color(0xFF5EEAD4)
        },
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "orb_rim_accent",
    )

    // Single lightweight transition driving breathing (~0.2 Hz = 5000 ms) and slow wave phase
    val infiniteTransition = rememberInfiniteTransition(label = "cognitive_orb_motion")
    val breathPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = TWO_PI,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orb_breath_phase",
    )
    val harmonicPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = TWO_PI,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    CoreState.IDLE -> 9000
                    CoreState.LISTENING -> 3200
                    CoreState.THINKING -> 2200
                    CoreState.SPEAKING -> 2800
                },
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orb_harmonic_phase",
    )

    // Pre-allocated Path objects to avoid GC churn during animation frames
    val outerPath = remember { Path() }
    val innerRimPath = remember { Path() }
    val causticPath = remember { Path() }

    val stateDescription = when (state) {
        CoreState.IDLE -> "Сфера: ожидание"
        CoreState.LISTENING -> "Сфера: слушаю голос"
        CoreState.THINKING -> "Сфера: обработка запроса"
        CoreState.SPEAKING -> "Сфера: озвучка ответа"
    }

    Canvas(
        modifier = modifier
            .size(220.dp)
            .testTag("cognitive_orb")
            .semantics { contentDescription = stateDescription },
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val minDim = size.minDimension
        val baseBreath = when (state) {
            CoreState.IDLE -> 1f + sin(breathPhase) * 0.018f
            CoreState.LISTENING -> 1f + sin(breathPhase * 2f) * (0.020f + clampedAudio * 0.025f)
            CoreState.THINKING -> 1f + sin(breathPhase * 3f) * 0.022f
            CoreState.SPEAKING -> 1f + sin(breathPhase * 2.5f) * 0.030f
        }
        val radius = minDim * 0.34f * stateScale * baseBreath

        val amp = when (state) {
            CoreState.IDLE -> radius * 0.032f
            CoreState.LISTENING -> radius * (0.042f + clampedAudio * 0.032f)
            CoreState.THINKING -> radius * 0.040f
            CoreState.SPEAKING -> radius * 0.052f
        }

        // 1. Soft atmospheric outer halo (cheap radial gradient, zero blur)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryGlow.copy(alpha = if (state == CoreState.IDLE) 0.17f else 0.28f),
                    primaryGlow.copy(alpha = if (state == CoreState.THINKING) 0.12f else 0.08f),
                    Color.Transparent,
                ),
                center = center,
                radius = radius * 1.56f,
            ),
            radius = radius * 1.56f,
            center = center,
        )

        // 2. State-specific outer acoustic / harmonic waves
        when (state) {
            CoreState.LISTENING -> drawListeningArcs(
                center = center,
                radius = radius,
                color = primaryGlow,
                phase = harmonicPhase,
                audioLevel = clampedAudio,
            )
            CoreState.SPEAKING -> drawSpeakingHalo(
                center = center,
                radius = radius,
                primary = primaryGlow,
                secondary = secondaryGlow,
                phase = harmonicPhase,
                path = innerRimPath,
            )
            else -> Unit
        }

        // 3. Organic glass-shell outer contour (3 smooth wave harmonics)
        buildHarmonicBlobPath(
            path = outerPath,
            center = center,
            baseRadius = radius,
            amp = amp,
            phase = harmonicPhase,
            freq1 = 3f,
            freq2 = 5f,
            freq3 = 7f,
        )

        // 4. Deep obsidian glass interior + specular subsurface caustics
        clipPath(outerPath) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to coreTint.copy(alpha = 0.94f),
                    0.55f to Color(0xFF060A10).copy(alpha = 0.97f),
                    0.88f to primaryGlow.copy(alpha = 0.26f),
                    1f to secondaryGlow.copy(alpha = 0.42f),
                    center = Offset(center.x - radius * 0.12f, center.y - radius * 0.14f),
                    radius = radius * 1.16f,
                ),
                radius = radius * 1.16f,
                center = center,
            )

            // Secondary warm/silver caustic reflection at lower-right
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        rimWarmAccent.copy(alpha = if (state == CoreState.THINKING) 0.34f else 0.22f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x + radius * 0.56f, center.y + radius * 0.42f),
                    radius = radius * 0.72f,
                ),
                radius = radius * 0.72f,
                center = Offset(center.x + radius * 0.56f, center.y + radius * 0.42f),
            )

            // Primary cyan/emerald caustic wave inside left-lower shell
            buildHarmonicBlobPath(
                path = causticPath,
                center = Offset(center.x - radius * 0.30f, center.y + radius * 0.18f),
                baseRadius = radius * 0.62f,
                amp = amp * 1.2f,
                phase = -harmonicPhase * 1.15f,
                freq1 = 2f,
                freq2 = 4f,
                freq3 = 5f,
            )
            drawPath(
                path = causticPath,
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = if (state == CoreState.SPEAKING) 0.38f else 0.24f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x - radius * 0.26f, center.y + radius * 0.14f),
                    radius = radius * 0.74f,
                ),
            )

            // State-specific dense amber-gold & white core for THINKING
            if (state == CoreState.THINKING) {
                drawThinkingCore(
                    center = center,
                    radius = radius,
                    amber = primaryGlow,
                    whiteGold = secondaryGlow,
                    phase = harmonicPhase,
                )
            }

            // Inner glass shell sheen arc (top-left bright liquid highlight)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (state == CoreState.THINKING) 0.38f else 0.52f),
                        secondaryGlow.copy(alpha = 0.24f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x - radius * 0.34f, center.y - radius * 0.40f),
                    radius = radius * 0.46f,
                ),
                radius = radius * 0.46f,
                center = Offset(center.x - radius * 0.34f, center.y - radius * 0.40f),
            )

            // Subtle lower specular crescent
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.34f),
                        rimWarmAccent.copy(alpha = 0.28f),
                        Color.Transparent,
                    ),
                    start = Offset(center.x - radius * 0.55f, center.y + radius * 0.65f),
                    end = Offset(center.x + radius * 0.70f, center.y - radius * 0.10f),
                ),
                startAngle = 15f,
                sweepAngle = 115f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.88f, center.y - radius * 0.88f),
                size = Size(radius * 1.76f, radius * 1.76f),
                style = Stroke(width = radius * 0.08f, cap = StrokeCap.Round),
            )

            // Inner refracted glass ring
            buildHarmonicBlobPath(
                path = innerRimPath,
                center = center,
                baseRadius = radius * 0.87f,
                amp = amp * 0.9f,
                phase = -harmonicPhase * 0.8f + 1.2f,
                freq1 = 3f,
                freq2 = 5f,
                freq3 = 6f,
            )
            drawPath(
                path = innerRimPath,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.40f),
                        primaryGlow.copy(alpha = 0.18f),
                        rimWarmAccent.copy(alpha = 0.26f),
                    ),
                    start = Offset(center.x - radius, center.y - radius),
                    end = Offset(center.x + radius, center.y + radius),
                ),
                style = Stroke(width = 1.6.dp.toPx()),
            )
        }

        // 5. Crisp outer liquid-glass rim highlight
        drawPath(
            path = outerPath,
            brush = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.72f),
                0.35f to primaryGlow.copy(alpha = 0.65f),
                0.72f to rimWarmAccent.copy(alpha = 0.55f),
                1f to Color.White.copy(alpha = 0.42f),
                start = Offset(center.x - radius, center.y - radius),
                end = Offset(center.x + radius, center.y + radius),
            ),
            style = Stroke(width = 2.dp.toPx()),
        )

        // Small crisp glass reflection dot at top-left shoulder
        rotate(degrees = -34f, pivot = center) {
            drawOval(
                color = Color.White.copy(alpha = if (state == CoreState.THINKING) 0.42f else 0.62f),
                topLeft = Offset(center.x - radius * 0.28f, center.y - radius * 0.86f),
                size = Size(radius * 0.56f, radius * 0.16f),
            )
        }
    }
}

private fun buildHarmonicBlobPath(
    path: Path,
    center: Offset,
    baseRadius: Float,
    amp: Float,
    phase: Float,
    freq1: Float,
    freq2: Float,
    freq3: Float,
) {
    path.reset()
    val step = TWO_PI / ORB_SEGMENTS
    var firstX = 0f
    var firstY = 0f
    for (i in 0 until ORB_SEGMENTS) {
        val theta = i * step
        val wave = sin(theta * freq1 + phase) * 0.50f +
            cos(theta * freq2 - phase * 1.3f) * 0.30f +
            sin(theta * freq3 + phase * 0.7f) * 0.20f
        val r = baseRadius + wave * amp
        val x = center.x + cos(theta) * r
        val y = center.y + sin(theta) * r
        if (i == 0) {
            firstX = x
            firstY = y
            path.moveTo(x, y)
        } else {
            path.lineTo(x, y)
        }
    }
    path.lineTo(firstX, firstY)
    path.close()
}

private fun DrawScope.drawListeningArcs(
    center: Offset,
    radius: Float,
    color: Color,
    phase: Float,
    audioLevel: Float,
) {
    val boost = 0.45f + audioLevel * 0.55f
    for (i in 0 until 3) {
        val ringOffset = ((phase / TWO_PI) + i * 0.33f) % 1f
        val ringRadius = radius * (1.09f + ringOffset * (0.28f + audioLevel * 0.16f))
        val alpha = (1f - ringOffset) * 0.34f * boost
        val topLeft = Offset(center.x - ringRadius, center.y - ringRadius)
        val arcSize = Size(ringRadius * 2f, ringRadius * 2f)
        val stroke = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
        // Left and right acoustic wave arcs mirroring the reference Listening state
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = -34f,
            sweepAngle = 68f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke,
        )
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = 146f,
            sweepAngle = 68f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke,
        )
    }
}

private fun DrawScope.drawSpeakingHalo(
    center: Offset,
    radius: Float,
    primary: Color,
    secondary: Color,
    phase: Float,
    path: Path,
) {
    buildHarmonicBlobPath(
        path = path,
        center = center,
        baseRadius = radius * 1.12f,
        amp = radius * 0.068f,
        phase = phase * 1.6f,
        freq1 = 4f,
        freq2 = 6f,
        freq3 = 2f,
    )
    drawPath(
        path = path,
        brush = Brush.linearGradient(
            colors = listOf(
                secondary.copy(alpha = 0.36f),
                primary.copy(alpha = 0.22f),
                secondary.copy(alpha = 0.30f),
            ),
            start = Offset(center.x - radius, center.y),
            end = Offset(center.x + radius, center.y),
        ),
        style = Stroke(width = 1.8.dp.toPx()),
    )
}

private fun DrawScope.drawThinkingCore(
    center: Offset,
    radius: Float,
    amber: Color,
    whiteGold: Color,
    phase: Float,
) {
    // Dense glowing star-core
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.92f),
            0.22f to whiteGold.copy(alpha = 0.72f),
            0.52f to amber.copy(alpha = 0.34f),
            1f to Color.Transparent,
            center = center,
            radius = radius * 0.85f,
        ),
        radius = radius * 0.85f,
        center = center,
    )

    // Three rotating energy filament arcs representing LiteRT Prefill / Thinking
    val baseDeg = phase * (180f / PI.toFloat())
    for (i in 0 until 3) {
        val deg = baseDeg * (if (i % 2 == 0) 1f else -1.2f) + i * 60f
        rotate(degrees = deg, pivot = center) {
            drawOval(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        whiteGold.copy(alpha = 0.58f),
                        amber.copy(alpha = 0.42f),
                        Color.Transparent,
                    ),
                    start = Offset(center.x - radius * 0.65f, center.y),
                    end = Offset(center.x + radius * 0.65f, center.y),
                ),
                topLeft = Offset(center.x - radius * 0.66f, center.y - radius * 0.22f),
                size = Size(radius * 1.32f, radius * 0.44f),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}
