package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.EngineState
import com.example.ui.BenchmarkUiState
import com.example.ui.theme.AmberWarmup
import com.example.ui.theme.BioluminescentCyan
import com.example.ui.theme.EmeraldReady
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.isActive

enum class CoreState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
}

/**
 * Maps real BenchmarkUiState directly to the 4 orb states:
 * - STT listening -> LISTENING
 * - Model loading / generating / PC streaming -> THINKING
 * - TTS speaking -> SPEAKING
 * - Otherwise -> IDLE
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
 * Converts STT RMS dB level (approx. -2..12 dB) into a normalized 0..1 amplitude.
 */
fun normalizeRmsToAudioLevel(rmsDb: Float): Float {
    if (rmsDb <= 0f) return 0f
    return ((rmsDb + 2f) / 14f).coerceIn(0f, 1f)
}

private const val ORB_SEGMENTS = 72
private const val TWO_PI = (2.0 * PI).toFloat()

/**
 * Stage R1 procedural Canvas orb (220.dp x 220.dp).
 * - Uses only radial/linear gradients, specular arcs, and pre-allocated Path buffers (no blur, minSdk 24 safe).
 * - Automatically stops all frame callbacks when the Lifecycle leaves RESUMED (app not on screen).
 */
@Composable
fun CognitiveOrb(
    state: CoreState,
    audioLevel: Float = 0f,
    isAnimationEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "orb_primary_glow",
    )

    val secondaryGlow by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFFD5E9F2)
            CoreState.LISTENING -> Color(0xFF7EE8FF)
            CoreState.THINKING -> Color(0xFFFFF4D2)
            CoreState.SPEAKING -> BioluminescentCyan
        },
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "orb_secondary_glow",
    )

    val coreTint by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFF0A1D26)
            CoreState.LISTENING -> Color(0xFF082A38)
            CoreState.THINKING -> Color(0xFF2B1C06)
            CoreState.SPEAKING -> Color(0xFF062C28)
        },
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "orb_core_tint",
    )

    val rimAccent by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFFC8BEB2)
            CoreState.LISTENING -> Color(0xFF56D7FF)
            CoreState.THINKING -> Color(0xFFFFD166)
            CoreState.SPEAKING -> Color(0xFF5EEAD4)
        },
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "orb_rim_accent",
    )

    // Lifecycle-gated frame clock: stops completely when app is paused/backgrounded
    var breathPhase by remember { mutableFloatStateOf(0f) }
    var harmonicPhase by remember { mutableFloatStateOf(0f) }
    val shouldAnimate = isResumed && isAnimationEnabled

    LaunchedEffect(shouldAnimate, state) {
        if (!shouldAnimate) return@LaunchedEffect
        val breathPeriodSec = 5.0f // ~0.2 Hz calm breathing
        val harmonicPeriodSec = when (state) {
            CoreState.IDLE -> 9.0f
            CoreState.LISTENING -> 3.2f
            CoreState.THINKING -> 2.2f
            CoreState.SPEAKING -> 2.8f
        }
        var lastFrameNs = withFrameNanos { it }
        while (isActive) {
            val nowNs = withFrameNanos { it }
            val dtSec = ((nowNs - lastFrameNs).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
            lastFrameNs = nowNs
            breathPhase = (breathPhase + (dtSec * TWO_PI / breathPeriodSec)) % TWO_PI
            harmonicPhase = (harmonicPhase + (dtSec * TWO_PI / harmonicPeriodSec)) % TWO_PI
        }
    }

    val outerPath = remember { Path() }
    val innerRimPath = remember { Path() }
    val causticPath = remember { Path() }

    val stateDescription = when (state) {
        CoreState.IDLE -> "Сфера: покой"
        CoreState.LISTENING -> "Сфера: слушание"
        CoreState.THINKING -> "Сфера: мышление"
        CoreState.SPEAKING -> "Сфера: озвучка"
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

        // Soft outer glow (radial gradient, zero blur)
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

        when (state) {
            CoreState.LISTENING -> drawListeningArcs(center, radius, primaryGlow, harmonicPhase, clampedAudio)
            CoreState.SPEAKING -> drawSpeakingHalo(center, radius, primaryGlow, secondaryGlow, harmonicPhase, innerRimPath)
            else -> Unit
        }

        buildHarmonicBlobPath(outerPath, center, radius, amp, harmonicPhase, 3f, 5f, 7f)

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

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        rimAccent.copy(alpha = if (state == CoreState.THINKING) 0.34f else 0.22f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x + radius * 0.56f, center.y + radius * 0.42f),
                    radius = radius * 0.72f,
                ),
                radius = radius * 0.72f,
                center = Offset(center.x + radius * 0.56f, center.y + radius * 0.42f),
            )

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

            if (state == CoreState.THINKING) {
                drawThinkingCore(center, radius, primaryGlow, secondaryGlow, harmonicPhase)
            }

            // Top-left specular highlight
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

            // Lower specular crescent
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.34f),
                        rimAccent.copy(alpha = 0.28f),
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

            buildHarmonicBlobPath(innerRimPath, center, radius * 0.87f, amp * 0.9f, -harmonicPhase * 0.8f + 1.2f, 3f, 5f, 6f)
            drawPath(
                path = innerRimPath,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.40f),
                        primaryGlow.copy(alpha = 0.18f),
                        rimAccent.copy(alpha = 0.26f),
                    ),
                    start = Offset(center.x - radius, center.y - radius),
                    end = Offset(center.x + radius, center.y + radius),
                ),
                style = Stroke(width = 1.6.dp.toPx()),
            )
        }

        // Crisp outer rim
        drawPath(
            path = outerPath,
            brush = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.72f),
                0.35f to primaryGlow.copy(alpha = 0.65f),
                0.72f to rimAccent.copy(alpha = 0.55f),
                1f to Color.White.copy(alpha = 0.42f),
                start = Offset(center.x - radius, center.y - radius),
                end = Offset(center.x + radius, center.y + radius),
            ),
            style = Stroke(width = 2.dp.toPx()),
        )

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
        drawArc(color.copy(alpha = alpha), -34f, 68f, false, topLeft, arcSize, style = stroke)
        drawArc(color.copy(alpha = alpha), 146f, 68f, false, topLeft, arcSize, style = stroke)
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
    buildHarmonicBlobPath(path, center, radius * 1.12f, radius * 0.068f, phase * 1.6f, 4f, 6f, 2f)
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
