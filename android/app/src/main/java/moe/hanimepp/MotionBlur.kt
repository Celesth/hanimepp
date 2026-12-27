package moe.hanimepp

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** How strongly scroll motion-blur and reveal blurs are rendered (0..1). */
val LocalMotionBlurStrength = compositionLocalOf { 0.55f }

const val ScrollRevealDurationMs = 380

val ScrollRevealEasing: CubicBezierEasing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

@Stable
class ScrollMotionBlurState {
    var blurPx by mutableFloatStateOf(0f)
    internal var decayJob: Job? = null

    internal fun bump(deltaY: Float, maxBlurPx: Float, scope: CoroutineScope) {
        if (maxBlurPx <= 0.1f) return
        val movement = abs(deltaY)
        if (movement < 0.25f) return
        val next = (blurPx + movement * 0.32f).coerceAtMost(maxBlurPx)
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
                animationSpec = tween(
                    durationMillis = ScrollRevealDurationMs,
                    easing = ScrollRevealEasing,
                ),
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
    val maxBlurPx = strength * 12f * density.density
    val connection = remember(state, scope, maxBlurPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                state.bump(available.y, maxBlurPx, scope)
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                state.bump(consumed.y, maxBlurPx, scope)
                return Offset.Zero
            }
        }
    }
    return this.nestedScroll(connection)
}

/**
 * Element-level motion blur driven by the shared scroll state. Apply this to
 * individual cards, headers and rows instead of a whole screen container.
 */
@Composable
fun Modifier.elementMotionBlur(
    state: ScrollMotionBlurState,
    maxBlurDp: Float = 12f,
): Modifier {
    val strength = LocalMotionBlurStrength.current.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val radiusDp = (state.blurPx / density.density)
        .coerceAtMost(maxBlurDp * strength)
        .coerceAtLeast(0f)
        .dp
    return if (strength > 0.01f && radiusDp.value > 0.05f) {
        blur(radius = radiusDp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        this
    }
}

@Composable
private fun rememberRevealProgress(): Float {
    var started by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(
            durationMillis = ScrollRevealDurationMs,
            easing = ScrollRevealEasing,
        ),
        label = "scrollReveal",
    )
    LaunchedEffect(Unit) {
        started = true
    }
    return progress
}

/**
 * Reveals text, images and cards as they scroll into composition with a
 * 380ms ease-out fade, lift and motion blur.
 */
@Composable
fun Modifier.scrollReveal(
    initialOffsetDp: Float = 14f,
    initialAlpha: Float = 0.18f,
    initialScale: Float = 0.985f,
): Modifier {
    val progress = rememberRevealProgress()
    val strength = LocalMotionBlurStrength.current.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val eased = 1f - (1f - progress) * (1f - progress)
    val blurPx = (1f - eased) * strength * 9f * density.density
    val offsetPx = (1f - eased) * initialOffsetDp * density.density
    val layered = this.graphicsLayer {
        alpha = initialAlpha + (1f - initialAlpha) * eased
        translationY = offsetPx
        val scale = initialScale + (1f - initialScale) * eased
        scaleX = scale
        scaleY = scale
    }
    return if (strength > 0.01f && blurPx > 0.05f) {
        layered.blur(radius = (blurPx / density.density).dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        layered
    }
}
