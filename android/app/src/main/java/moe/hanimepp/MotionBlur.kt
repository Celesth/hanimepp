package moe.hanimepp

import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** How strongly scroll motion-blur and reveal blurs are rendered (0..1). */
val LocalMotionBlurStrength = compositionLocalOf { 0.55f }

/** Long enough for the reveal to be perceptible while staying responsive. */
const val ScrollRevealDurationMs = 700

val ScrollRevealEasing: CubicBezierEasing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

/** Reused animation specs so each item does not allocate new ones. */
private val ScrollRevealSpec = tween<Float>(
    durationMillis = ScrollRevealDurationMs,
    easing = ScrollRevealEasing,
)

private val ScrollDecaySpec = tween<Float>(
    durationMillis = ScrollRevealDurationMs,
    easing = ScrollRevealEasing,
)

/**
 * Remembers which reveal keys have already played. Cards that were revealed
 * once keep their final state when they scroll off screen, return to a lazy
 * row, or when a screen is opened again.
 */
private object ScrollRevealCache {
    private val revealed = ConcurrentHashMap.newKeySet<String>()

    fun isRevealed(key: String): Boolean = key in revealed

    fun markRevealed(key: String) {
        if (revealed.size > MAX_ENTRIES) {
            revealed.clear()
        }
        revealed.add(key)
    }

    private const val MAX_ENTRIES = 4_000
}

@Stable
class ScrollMotionBlurState {
    var blurPx by mutableFloatStateOf(0f)
    internal var decayJob: Job? = null

    internal fun bump(deltaY: Float, maxBlurPx: Float, scope: CoroutineScope) {
        if (maxBlurPx <= 0.1f) return
        val movement = abs(deltaY)
        if (movement < 0.25f) return
        val next = (blurPx + movement * 0.28f).coerceAtMost(maxBlurPx)
        if (next <= blurPx && decayJob?.isActive == true) {
            return
        }
        blurPx = maxOf(blurPx, next)
        decayJob?.cancel()
        val start = blurPx
        decayJob = scope.launch {
            animate(
                initialValue = start,
                targetValue = 0f,
                animationSpec = ScrollDecaySpec,
            ) { value, _ ->
                blurPx = value
            }
        }
    }
}

@Composable
fun rememberScrollMotionBlurState(): ScrollMotionBlurState = remember { ScrollMotionBlurState() }

/**
 * Tracks scroll velocity for a scrollable child. The container itself stays
 * crisp; individual items opt into motion blur with [elementMotionBlur].
 */
@Composable
fun Modifier.scrollMotionBlur(state: ScrollMotionBlurState): Modifier {
    val strength = LocalMotionBlurStrength.current.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val maxBlurPx = strength * 10f * density.density
    val connection = remember(state, scope, maxBlurPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: NestedScrollSource): androidx.compose.ui.geometry.Offset {
                state.bump(available.y, maxBlurPx, scope)
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                state.bump(consumed.y, maxBlurPx, scope)
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    return this.nestedScroll(connection)
}

/**
 * Element-level motion blur driven by the shared scroll state. The blur is
 * applied inside the graphics layer and reads the animated radius in the draw
 * phase, so scrolling never recomposes cards or rows.
 */
@Composable
fun Modifier.elementMotionBlur(
    state: ScrollMotionBlurState,
    maxBlurDp: Float = 10f,
): Modifier {
    val strength = LocalMotionBlurStrength.current.coerceIn(0f, 1f)
    if (strength <= 0.01f) return this
    val density = LocalDensity.current
    val maxBlurPx = maxBlurDp * strength * density.density
    return this.graphicsLayer {
        val radius = state.blurPx.coerceIn(0f, maxBlurPx)
        renderEffect = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && radius > 0.35f
        ) {
            BlurEffect(radius, radius, TileMode.Clamp)
        } else {
            null
        }
    }
}

@Composable
private fun rememberRevealProgress(revealKey: String?): androidx.compose.runtime.State<Float> {
    val started = if (revealKey != null) {
        rememberSaveable(revealKey) {
            mutableStateOf(ScrollRevealCache.isRevealed(revealKey))
        }
    } else {
        rememberSaveable { mutableStateOf(false) }
    }
    LaunchedEffect(revealKey) {
        if (!started.value) {
            started.value = true
        }
        if (revealKey != null) {
            ScrollRevealCache.markRevealed(revealKey)
        }
    }
    val progress = animateFloatAsState(
        targetValue = if (started.value) 1f else 0f,
        animationSpec = ScrollRevealSpec,
        label = "scrollReveal",
    )
    return progress
}

/**
 * Reveals text, images and cards as they enter composition with a cached
 * 700ms ease-out fade and lift. State is read in the graphics layer so the
 * animation runs without recomposing the item on every frame, and previously
 * revealed items skip the animation entirely to keep scrolling smooth.
 */
@Composable
fun Modifier.scrollReveal(
    revealKey: String? = null,
    initialOffsetDp: Float = 14f,
    initialAlpha: Float = 0f,
    initialScale: Float = 0.985f,
): Modifier {
    val progress = rememberRevealProgress(revealKey)
    val density = LocalDensity.current
    val offsetPx = initialOffsetDp * density.density
    return this.graphicsLayer {
        val eased = 1f - (1f - progress.value) * (1f - progress.value)
        alpha = initialAlpha + (1f - initialAlpha) * eased
        translationY = (1f - eased) * offsetPx
        val scale = initialScale + (1f - initialScale) * eased
        scaleX = scale
        scaleY = scale
    }
}
