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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.EngineState
import com.example.ui.BenchmarkUiState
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

private const val BUBBLE_SEGMENTS = 96
private const val TWO_PI = (2.0 * PI).toFloat()

/**
 * Holds cached Brushes, Strokes, and Path buffers so steady-state animation frames
 * perform zero Path/Brush/Stroke allocations.
 */
private class BubbleRenderCache {
    val outerPath = Path()
    val innerRimPath = Path()
    val speakingHaloPath = Path()
    val glintTopLeftPath = Path()
    val glintBottomRightPath = Path()
    val glintLeftLowerPath = Path()
    val glintUpperRightPath = Path()
    val sparkPath = Path()
    val sparkBranchPath = Path()
    val xs = FloatArray(BUBBLE_SEGMENTS)
    val ys = FloatArray(BUBBLE_SEGMENTS)

    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedPrimary = Color.Unspecified
    private var cachedSecondary = Color.Unspecified
    private var cachedWarm = Color.Unspecified
    private var cachedAccentWhite = Color.Unspecified
    private var cachedDensity = -1f

    lateinit var outerGlowBrush: Brush
    lateinit var glassBodyBrush: Brush
    lateinit var iridescentRimBrush: Brush
    lateinit var innerRibbonBrush: Brush
    lateinit var glintTopLeftBrush: Brush
    lateinit var glintBottomRightBrush: Brush
    lateinit var glintLeftLowerBrush: Brush
    lateinit var glintUpperRightBrush: Brush
    lateinit var thinkingCoreBrush: Brush
    lateinit var speakingHaloBrush: Brush

    lateinit var outerRimStroke: Stroke
    lateinit var outerGlowRimStroke: Stroke
    lateinit var innerRibbonStroke: Stroke
    lateinit var listeningArcStroke: Stroke
    lateinit var listeningArcThinStroke: Stroke
    lateinit var sparkGlowStroke: Stroke
    lateinit var sparkCoreStroke: Stroke
    lateinit var sparkBranchStroke: Stroke
    lateinit var speakingHaloStroke: Stroke

    fun ensureUpdated(
        width: Float,
        height: Float,
        density: Float,
        primary: Color,
        secondary: Color,
        warm: Color,
        accentWhite: Color,
    ) {
        if (
            cachedWidth == width &&
            cachedHeight == height &&
            cachedDensity == density &&
            cachedPrimary == primary &&
            cachedSecondary == secondary &&
            cachedWarm == warm &&
            cachedAccentWhite == accentWhite
        ) {
            return
        }
        cachedWidth = width
        cachedHeight = height
        cachedDensity = density
        cachedPrimary = primary
        cachedSecondary = secondary
        cachedWarm = warm
        cachedAccentWhite = accentWhite

        val center = Offset(width / 2f, height / 2f)
        val r = minOf(width, height) * 0.35f

        outerGlowBrush = Brush.radialGradient(
            0f to primary.copy(alpha = 0.06f),
            0.56f to primary.copy(alpha = 0.22f),
            0.78f to secondary.copy(alpha = 0.09f),
            1f to Color.Transparent,
            center = center,
            radius = r * 1.48f,
        )

        // Transparent center soap-bubble Fresnel fill: almost completely clear inside, soft glass rim.
        glassBodyBrush = Brush.radialGradient(
            0f to Color.Transparent,
            0.52f to primary.copy(alpha = 0.03f),
            0.76f to primary.copy(alpha = 0.14f),
            0.90f to secondary.copy(alpha = 0.26f),
            1f to accentWhite.copy(alpha = 0.42f),
            center = Offset(center.x - r * 0.04f, center.y - r * 0.05f),
            radius = r * 1.08f,
        )

        // Iridescent thin-film rim transitioning between cyan, turquoise, white, and warm amber/peach.
        iridescentRimBrush = Brush.sweepGradient(
            0.00f to primary.copy(alpha = 0.88f),
            0.14f to secondary.copy(alpha = 0.78f),
            0.27f to accentWhite.copy(alpha = 0.92f),
            0.42f to warm.copy(alpha = 0.68f),
            0.57f to primary.copy(alpha = 0.74f),
            0.73f to accentWhite.copy(alpha = 0.88f),
            0.86f to warm.copy(alpha = 0.56f),
            1.00f to primary.copy(alpha = 0.88f),
            center = center,
        )

        innerRibbonBrush = Brush.sweepGradient(
            0.00f to accentWhite.copy(alpha = 0.36f),
            0.25f to primary.copy(alpha = 0.48f),
            0.50f to warm.copy(alpha = 0.38f),
            0.75f to secondary.copy(alpha = 0.44f),
            1.00f to accentWhite.copy(alpha = 0.36f),
            center = center,
        )

        // 4 distinct soft internal specular/caustic glints (no sharp pills, no real-time blur).
        glintTopLeftBrush = Brush.radialGradient(
            0f to accentWhite.copy(alpha = 0.78f),
            0.35f to secondary.copy(alpha = 0.44f),
            0.72f to primary.copy(alpha = 0.14f),
            1f to Color.Transparent,
            center = Offset(center.x - r * 0.36f, center.y - r * 0.42f),
            radius = r * 0.58f,
        )

        glintBottomRightBrush = Brush.radialGradient(
            0f to accentWhite.copy(alpha = 0.52f),
            0.38f to warm.copy(alpha = 0.30f),
            0.75f to primary.copy(alpha = 0.14f),
            1f to Color.Transparent,
            center = Offset(center.x + r * 0.42f, center.y + r * 0.46f),
            radius = r * 0.54f,
        )

        glintLeftLowerBrush = Brush.radialGradient(
            0f to secondary.copy(alpha = 0.42f),
            0.50f to primary.copy(alpha = 0.18f),
            1f to Color.Transparent,
            center = Offset(center.x - r * 0.62f, center.y + r * 0.24f),
            radius = r * 0.36f,
        )

        glintUpperRightBrush = Brush.radialGradient(
            0f to accentWhite.copy(alpha = 0.40f),
            0.46f to warm.copy(alpha = 0.24f),
            1f to Color.Transparent,
            center = Offset(center.x + r * 0.54f, center.y - r * 0.36f),
            radius = r * 0.34f,
        )

        thinkingCoreBrush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.96f),
            0.16f to Color(0xFFFFEFC2).copy(alpha = 0.80f),
            0.40f to Color(0xFFFBBF24).copy(alpha = 0.38f),
            0.72f to Color(0xFFD97706).copy(alpha = 0.14f),
            1f to Color.Transparent,
            center = center,
            radius = r * 0.88f,
        )

        speakingHaloBrush = Brush.sweepGradient(
            0.00f to secondary.copy(alpha = 0.42f),
            0.30f to primary.copy(alpha = 0.24f),
            0.60f to accentWhite.copy(alpha = 0.32f),
            0.85f to primary.copy(alpha = 0.20f),
            1.00f to secondary.copy(alpha = 0.42f),
            center = center,
        )

        outerRimStroke = Stroke(width = 1.75f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        outerGlowRimStroke = Stroke(width = 5.0f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        innerRibbonStroke = Stroke(width = 1.15f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        listeningArcStroke = Stroke(width = 1.35f * density, cap = StrokeCap.Round)
        listeningArcThinStroke = Stroke(width = 0.9f * density, cap = StrokeCap.Round)
        sparkGlowStroke = Stroke(width = 3.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        sparkCoreStroke = Stroke(width = 1.05f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        sparkBranchStroke = Stroke(width = 0.75f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        speakingHaloStroke = Stroke(width = 2.0f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
}

/**
 * R1.1 procedural glass-bubble orb on Compose Canvas (220.dp x 220.dp):
 * - Transparent center with Fresnel glass falloff and 6-7 soft organic edge waves.
 * - Iridescent rim (cyan, turquoise, white, subtle warm sheen) + 4 distinct soft internal highlights.
 * - Idle: cool icy cyan, slow ~0.2 Hz breathing.
 * - Listening: blue with left/right concentric wave arcs driven by real mic audioLevel.
 * - Thinking: warm amber core with branching electric discharges (no ellipses/orbits).
 * - Speaking: turquoise soft glow with pulsing wavy edge.
 * - Reuses cached Path, Brush, and Stroke instances; pauses animation completely outside RESUMED.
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
            CoreState.LISTENING -> 1.04f + (clampedAudio * 0.045f)
            CoreState.THINKING -> 0.98f
            CoreState.SPEAKING -> 1.02f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "bubble_scale",
    )

    val primaryColor by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFF5CE1F5)      // cool icy cyan
            CoreState.LISTENING -> Color(0xFF38BDF8) // blue
            CoreState.THINKING -> Color(0xFFF59E0B)  // warm amber
            CoreState.SPEAKING -> Color(0xFF2DD4BF)  // turquoise
        },
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "bubble_primary",
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFF9BEFFF)      // pale aqua-blue
            CoreState.LISTENING -> Color(0xFF60A5FA) // sky blue
            CoreState.THINKING -> Color(0xFFFDE68A)  // soft gold
            CoreState.SPEAKING -> Color(0xFF2CE6FF)  // bright turquoise-cyan
        },
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "bubble_secondary",
    )

    val warmColor by animateColorAsState(
        targetValue = when (state) {
            CoreState.IDLE -> Color(0xFFE7CBB5)      // subtle warm glass edge whisper
            CoreState.LISTENING -> Color(0xFFA5D8FF) // crisp cool ice
            CoreState.THINKING -> Color(0xFFFFB547)  // rich amber-gold
            CoreState.SPEAKING -> Color(0xFF99F6E4)  // pale mint turquoise
        },
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "bubble_warm",
    )

    val accentWhite = Color(0xFFF4FBFF)

    // Lifecycle-gated frame clock: stops completely when screen/app is not RESUMED.
    var breathPhase by remember { mutableFloatStateOf(0f) }
    var shapePhase by remember { mutableFloatStateOf(0f) }
    val shouldAnimate = isResumed && isAnimationEnabled

    LaunchedEffect(shouldAnimate, state) {
        if (!shouldAnimate) return@LaunchedEffect
        val breathPeriodSec = 5.0f // ~0.2 Hz calm breathing
        val shapePeriodSec = when (state) {
            CoreState.IDLE -> 11.5f
            CoreState.LISTENING -> 4.2f
            CoreState.THINKING -> 3.0f
            CoreState.SPEAKING -> 3.2f
        }
        var lastFrameNs = withFrameNanos { it }
        while (isActive) {
            val nowNs = withFrameNanos { it }
            val dtSec = ((nowNs - lastFrameNs).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
            lastFrameNs = nowNs
            breathPhase = (breathPhase + (dtSec * TWO_PI / breathPeriodSec)) % TWO_PI
            shapePhase = (shapePhase + (dtSec * TWO_PI / shapePeriodSec)) % TWO_PI
        }
    }

    val cache = remember { BubbleRenderCache() }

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
        val baseRadius = size.minDimension * 0.35f

        cache.ensureUpdated(
            width = size.width,
            height = size.height,
            density = density,
            primary = primaryColor,
            secondary = secondaryColor,
            warm = warmColor,
            accentWhite = accentWhite,
        )

        val breathScale = stateScale * when (state) {
            CoreState.IDLE -> 1f + sin(breathPhase) * 0.018f
            CoreState.LISTENING -> 1f + sin(breathPhase * 2f) * (0.016f + clampedAudio * 0.028f)
            CoreState.THINKING -> 1f + sin(breathPhase * 2.5f) * 0.018f
            CoreState.SPEAKING -> 1f + sin(breathPhase * 3.0f) * 0.032f
        }

        val waveAmp = baseRadius * when (state) {
            CoreState.IDLE -> 0.038f
            CoreState.LISTENING -> 0.042f + clampedAudio * 0.024f
            CoreState.THINKING -> 0.042f
            CoreState.SPEAKING -> 0.056f
        }

        // Listening arcs stay centered on real bubble radius outside the wavy body.
        if (state == CoreState.LISTENING) {
            drawListeningSideArcs(
                center = center,
                radius = baseRadius * breathScale,
                color = secondaryColor,
                phase = shapePhase,
                audioLevel = clampedAudio,
                mainStroke = cache.listeningArcStroke,
                thinStroke = cache.listeningArcThinStroke,
            )
        }

        // Apply breathing via Canvas transform so cached Brushes stay valid with 0 allocations.
        scale(scaleX = breathScale, scaleY = breathScale, pivot = center) {
            // Soft outer halo (subtle in Idle, stronger in Speaking/Thinking).
            val haloAlpha = when (state) {
                CoreState.IDLE -> 0.55f
                CoreState.LISTENING -> 0.72f + clampedAudio * 0.20f
                CoreState.THINKING -> 0.85f
                CoreState.SPEAKING -> 0.90f + sin(shapePhase * 2f) * 0.10f
            }
            drawCircle(
                brush = cache.outerGlowBrush,
                radius = baseRadius * 1.48f,
                center = center,
                alpha = haloAlpha.coerceIn(0f, 1f),
            )

            // Speaking outer pulsing turquoise aura ribbon.
            if (state == CoreState.SPEAKING) {
                buildOrganicBubblePath(
                    path = cache.speakingHaloPath,
                    xs = cache.xs,
                    ys = cache.ys,
                    center = center,
                    baseRadius = baseRadius * (1.10f + sin(shapePhase * 2f) * 0.025f),
                    amp = waveAmp * 1.25f,
                    phase = -shapePhase * 1.35f,
                    freq1 = 6f,
                    freq2 = 7f,
                    freq3 = 3f,
                )
                drawPath(
                    path = cache.speakingHaloPath,
                    brush = cache.speakingHaloBrush,
                    style = cache.speakingHaloStroke,
                    alpha = 0.75f,
                )
            }

            // Build the 6-7 wave organic glass bubble contour.
            buildOrganicBubblePath(
                path = cache.outerPath,
                xs = cache.xs,
                ys = cache.ys,
                center = center,
                baseRadius = baseRadius,
                amp = waveAmp,
                phase = shapePhase,
                freq1 = 6f,
                freq2 = 7f,
                freq3 = 3f,
            )

            clipPath(cache.outerPath) {
                // 1. Transparent center with Fresnel glass rim tint.
                drawCircle(
                    brush = cache.glassBodyBrush,
                    radius = baseRadius * 1.08f,
                    center = center,
                )

                // 2. Inner refracted thin-film caustic ribbon slightly offset from the rim.
                buildOrganicBubblePath(
                    path = cache.innerRimPath,
                    xs = cache.xs,
                    ys = cache.ys,
                    center = Offset(center.x + baseRadius * 0.015f, center.y + baseRadius * 0.01f),
                    baseRadius = baseRadius * 0.89f,
                    amp = waveAmp * 1.05f,
                    phase = -shapePhase * 0.78f + 0.9f,
                    freq1 = 6f,
                    freq2 = 7f,
                    freq3 = 2f,
                )
                drawPath(
                    path = cache.innerRimPath,
                    brush = cache.innerRibbonBrush,
                    style = cache.innerRibbonStroke,
                )

                // 3. Thinking: warm amber core with thin branching electrical discharges (NO ellipses).
                if (state == CoreState.THINKING) {
                    drawThinkingLightningCore(
                        center = center,
                        radius = baseRadius,
                        phase = shapePhase,
                        coreBrush = cache.thinkingCoreBrush,
                        mainPath = cache.sparkPath,
                        branchPath = cache.sparkBranchPath,
                        glowStroke = cache.sparkGlowStroke,
                        coreStroke = cache.sparkCoreStroke,
                        branchStroke = cache.sparkBranchStroke,
                    )
                }

                // 4. Four soft internal highlights of different shapes (zero real-time blur).
                buildCrescentGlintPath(
                    path = cache.glintTopLeftPath,
                    center = center,
                    radius = baseRadius,
                    angleStartDeg = -148f,
                    angleSweepDeg = 76f,
                    innerRatio = 0.60f,
                    outerRatio = 0.92f,
                    drift = sin(shapePhase * 0.7f) * 2.5f,
                )
                drawPath(
                    path = cache.glintTopLeftPath,
                    brush = cache.glintTopLeftBrush,
                    alpha = if (state == CoreState.THINKING) 0.70f else 0.95f,
                )

                buildCrescentGlintPath(
                    path = cache.glintBottomRightPath,
                    center = center,
                    radius = baseRadius,
                    angleStartDeg = 18f,
                    angleSweepDeg = 82f,
                    innerRatio = 0.66f,
                    outerRatio = 0.93f,
                    drift = -cos(shapePhase * 0.6f) * 2.0f,
                )
                drawPath(
                    path = cache.glintBottomRightPath,
                    brush = cache.glintBottomRightBrush,
                    alpha = 0.85f,
                )

                buildCrescentGlintPath(
                    path = cache.glintLeftLowerPath,
                    center = center,
                    radius = baseRadius,
                    angleStartDeg = 128f,
                    angleSweepDeg = 42f,
                    innerRatio = 0.72f,
                    outerRatio = 0.90f,
                    drift = sin(shapePhase * 0.9f + 1.2f) * 1.8f,
                )
                drawPath(
                    path = cache.glintLeftLowerPath,
                    brush = cache.glintLeftLowerBrush,
                    alpha = 0.78f,
                )

                buildCrescentGlintPath(
                    path = cache.glintUpperRightPath,
                    center = center,
                    radius = baseRadius,
                    angleStartDeg = -58f,
                    angleSweepDeg = 34f,
                    innerRatio = 0.74f,
                    outerRatio = 0.91f,
                    drift = cos(shapePhase * 0.8f + 0.5f) * 1.5f,
                )
                drawPath(
                    path = cache.glintUpperRightPath,
                    brush = cache.glintUpperRightBrush,
                    alpha = 0.72f,
                )
            }

            // Iridescent rim slowly shimmering around the 6-7 wave edge.
            val shimmerDeg = shapePhase * (180f / PI.toFloat()) * 0.35f
            rotate(degrees = shimmerDeg, pivot = center) {
                // Soft glass rim glow underneath
                drawPath(
                    path = cache.outerPath,
                    brush = cache.iridescentRimBrush,
                    style = cache.outerGlowRimStroke,
                    alpha = if (state == CoreState.SPEAKING) 0.24f else 0.16f,
                )
            }
            // Crisp iridescent glass rim aligned strictly to contour
            drawPath(
                path = cache.outerPath,
                brush = cache.iridescentRimBrush,
                style = cache.outerRimStroke,
            )
        }
    }
}

/**
 * Generates a silky-smooth closed contour with 6-7 organic soft lobes using quadratic Bézier midpoints.
 * Uses pre-allocated FloatArray buffers to avoid per-frame allocations.
 */
private fun buildOrganicBubblePath(
    path: Path,
    xs: FloatArray,
    ys: FloatArray,
    center: Offset,
    baseRadius: Float,
    amp: Float,
    phase: Float,
    freq1: Float,
    freq2: Float,
    freq3: Float,
) {
    val step = TWO_PI / BUBBLE_SEGMENTS
    for (i in 0 until BUBBLE_SEGMENTS) {
        val theta = i * step
        val wave = sin(theta * freq1 + phase) * 0.44f +
            cos(theta * freq2 - phase * 0.85f) * 0.34f +
            sin(theta * freq3 + phase * 0.45f) * 0.22f
        val r = baseRadius + wave * amp
        xs[i] = center.x + cos(theta) * r
        ys[i] = center.y + sin(theta) * r
    }

    path.reset()
    val last = BUBBLE_SEGMENTS - 1
    path.moveTo((xs[last] + xs[0]) * 0.5f, (ys[last] + ys[0]) * 0.5f)
    for (i in 0 until BUBBLE_SEGMENTS) {
        val next = (i + 1) % BUBBLE_SEGMENTS
        val midX = (xs[i] + xs[next]) * 0.5f
        val midY = (ys[i] + ys[next]) * 0.5f
        path.quadraticTo(xs[i], ys[i], midX, midY)
    }
    path.close()
}

/**
 * Builds a tapered organic crescent reflection path inside the glass bubble.
 */
private fun buildCrescentGlintPath(
    path: Path,
    center: Offset,
    radius: Float,
    angleStartDeg: Float,
    angleSweepDeg: Float,
    innerRatio: Float,
    outerRatio: Float,
    drift: Float,
) {
    path.reset()
    val steps = 14
    val startRad = ((angleStartDeg + drift) * PI / 180.0).toFloat()
    val sweepRad = (angleSweepDeg * PI / 180.0).toFloat()

    // Outer edge
    for (i in 0..steps) {
        val t = i.toFloat() / steps
        val angle = startRad + sweepRad * t
        val taper = sin(t * PI.toFloat())
        val r = radius * (outerRatio - (1f - taper) * 0.04f)
        val x = center.x + cos(angle) * r
        val y = center.y + sin(angle) * r
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    // Inner tapered return edge
    for (i in steps downTo 0) {
        val t = i.toFloat() / steps
        val angle = startRad + sweepRad * t
        val taper = sin(t * PI.toFloat())
        val thickness = (outerRatio - innerRatio) * taper
        val r = radius * (outerRatio - thickness - 0.01f)
        path.lineTo(center.x + cos(angle) * r, center.y + sin(angle) * r)
    }
    path.close()
}

/**
 * Listening state: concentric curved wave arcs radiating strictly on LEFT and RIGHT sides
 * responding to real microphone audioLevel (0..1).
 */
private fun DrawScope.drawListeningSideArcs(
    center: Offset,
    radius: Float,
    color: Color,
    phase: Float,
    audioLevel: Float,
    mainStroke: Stroke,
    thinStroke: Stroke,
) {
    val boost = 0.42f + audioLevel * 0.58f
    val arcCount = 4
    for (i in 0 until arcCount) {
        val progress = ((phase / TWO_PI) + i.toFloat() / arcCount) % 1f
        val ringR = radius * (1.07f + progress * (0.28f + audioLevel * 0.18f))
        val fade = sin(progress * PI.toFloat()).coerceIn(0f, 1f)
        val alpha = fade * (0.34f - i * 0.03f) * boost
        val topLeft = Offset(center.x - ringR, center.y - ringR)
        val arcSize = Size(ringR * 2f, ringR * 2f)
        val sweep = 48f + (1f - progress) * 26f
        val stroke = if (i % 2 == 0) mainStroke else thinStroke

        // Right side wave arc
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = -sweep / 2f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke,
        )
        // Left side wave arc
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = 180f - sweep / 2f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke,
        )
    }
}

/**
 * Thinking state: bright warm amber/white-gold core in the center with thin branching
 * electrical discharges radiating smoothly outward (no ellipses or orbital rings).
 */
private fun DrawScope.drawThinkingLightningCore(
    center: Offset,
    radius: Float,
    phase: Float,
    coreBrush: Brush,
    mainPath: Path,
    branchPath: Path,
    glowStroke: Stroke,
    coreStroke: Stroke,
    branchStroke: Stroke,
) {
    val pulse = 0.90f + sin(phase * 3f) * 0.10f
    drawCircle(
        brush = coreBrush,
        radius = radius * 0.88f,
        center = center,
        alpha = pulse,
    )

    mainPath.reset()
    branchPath.reset()

    val rayCount = 10
    val segments = 6
    val warmSparkColor = Color(0xFFFFB74D)
    val hotWhiteColor = Color(0xFFFFF8E1)

    for (rIdx in 0 until rayCount) {
        val baseAngle = (rIdx.toFloat() / rayCount) * TWO_PI +
            sin(phase * 0.8f + rIdx * 1.7f) * 0.16f
        val maxLen = radius * (0.64f + (sin(rIdx * 2.9f + phase * 1.5f) * 0.5f + 0.5f) * 0.25f)

        var prevX = center.x
        var prevY = center.y
        mainPath.moveTo(prevX, prevY)

        for (s in 1..segments) {
            val frac = s.toFloat() / segments
            val jitter = sin(phase * 2.4f + rIdx * 3.1f + s * 2.3f) * 0.18f * frac +
                cos(phase * 1.7f - rIdx * 1.9f + s * 3.7f) * 0.08f
            val a = baseAngle + jitter
            val dist = maxLen * frac
            val nx = center.x + cos(a) * dist
            val ny = center.y + sin(a) * dist
            mainPath.lineTo(nx, ny)

            // Secondary fine forks branching off around mid-length.
            if (s == 3 || (s == 4 && rIdx % 2 == 0)) {
                val side = if ((rIdx + s) % 2 == 0) 1f else -1f
                val forkAngle = a + side * (0.42f + 0.18f * sin(phase * 1.9f + rIdx))
                val forkMidLen = radius * (0.14f + 0.06f * (s - 2))
                val f1x = nx + cos(forkAngle) * (forkMidLen * 0.55f)
                val f1y = ny + sin(forkAngle) * (forkMidLen * 0.55f)
                val f2Angle = forkAngle + side * (0.28f * cos(phase * 2.1f + s))
                val f2x = f1x + cos(f2Angle) * (forkMidLen * 0.55f)
                val f2y = f1y + sin(f2Angle) * (forkMidLen * 0.55f)
                branchPath.moveTo(nx, ny)
                branchPath.lineTo(f1x, f1y)
                branchPath.lineTo(f2x, f2y)

                drawCircle(
                    color = hotWhiteColor.copy(alpha = 0.48f),
                    radius = 1.6f * density,
                    center = Offset(f2x, f2y),
                )
            }

            prevX = nx
            prevY = ny
        }

        // Faint node glow at ray termination near the glass edge.
        drawCircle(
            color = warmSparkColor.copy(alpha = 0.42f),
            radius = 2.4f * density,
            center = Offset(prevX, prevY),
        )
    }

    // Soft outer amber glow stroke + crisp white-gold inner plasma line.
    drawPath(path = mainPath, color = warmSparkColor.copy(alpha = 0.36f), style = glowStroke)
    drawPath(path = mainPath, color = hotWhiteColor.copy(alpha = 0.88f), style = coreStroke)
    drawPath(path = branchPath, color = warmSparkColor.copy(alpha = 0.28f), style = glowStroke)
    drawPath(path = branchPath, color = hotWhiteColor.copy(alpha = 0.72f), style = branchStroke)

    // Bright incandescent star-point core.
    drawCircle(
        color = Color.White.copy(alpha = 0.96f),
        radius = radius * 0.085f * pulse,
        center = center,
    )
}
