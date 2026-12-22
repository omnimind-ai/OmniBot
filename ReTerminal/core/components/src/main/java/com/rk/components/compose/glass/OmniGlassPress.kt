// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.components.compose.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

// FlClashElasticPress (elastic_press.dart).
private const val PressGrowth = 0.25f
// A cap pressed from afar has no finger to follow, so it swells less than a control under one.
private const val KeyGrowth = 0.1f
private const val LiftSnap = 0.975f
private const val HoverSwell = 0.4f
private const val PullLimit = 7f / 32f
private const val PullStretch = 0.5f

internal val PressSpring: AnimationSpec<Float> = spring(dampingRatio = 0.593f, stiffness = 311f)
private val HoverSpring: AnimationSpec<Float> = spring(dampingRatio = 0.68f, stiffness = 157.91f)
private val TrackSpring: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 2741.56f)

private fun rubberBand(overshoot: Float, limit: Float): Float {
    if (limit <= 0f) return 0f
    val pull = 1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)
    return limit * pull * sign(overshoot)
}

/**
 * The elastic press of a glass control, shared by whatever swells it: a finger on the control,
 * a key held down, or a panel moved from elsewhere. [press], [drag], [release] and [hover] take
 * positions in the control's own coordinates.
 */
@Stable
class OmniGlassPressState internal constructor(internal val scope: CoroutineScope) {
    internal val lift = Animatable(0f)
    private val hovering = Animatable(0f)
    internal val pullX = Animatable(0f)
    internal val pullY = Animatable(0f)
    private val light = Animatable(0f)
    internal var origin by mutableStateOf(Offset.Unspecified)
        private set
    internal var fading by mutableStateOf(false)
        private set
    internal var motion by mutableStateOf(true)
    internal var enabled = true
    internal var releasing by mutableStateOf(false)
        private set
    private var hovers = 0

    private val active get() = enabled && motion

    /** The light a press casts, from 0 to 1. Hovering and focusing cast none. */
    val glowPress: Float get() = light.value

    /** The swell itself: a press, plus what a hover adds where no press is. */
    val effectiveLift: Float get() = lift.value + (1f - lift.value) * hovering.value

    /** How far a drag has carried the control from where it rests. */
    val pull: Offset get() = Offset(pullX.value, pullY.value)

    private fun Animatable<Float, AnimationVector1D>.chase(target: Float, spec: AnimationSpec<Float>) {
        scope.launch {
            try {
                animateTo(target, spec)
            } catch (_: CancellationException) {
                // A newer target, or the composition, ended this one.
            }
        }
    }

    /** Springs back from the top of the swell; [rememberOmniGlassPressState] calls it at the snap. */
    internal fun settle() {
        if (!releasing || lift.value < LiftSnap) return
        releasing = false
        lift.chase(0f, PressSpring)
    }

    internal fun cancelPull() {
        pullX.chase(0f, PressSpring)
        pullY.chase(0f, PressSpring)
    }

    fun press(localPosition: Offset) {
        if (!active) return
        origin = localPosition
        releasing = false
        fading = false
        light.chase(1f, tween(GlassOptics.GLOW_IN_MS, easing = EaseOut))
        lift.chase(1f, PressSpring)
    }

    /** [size] is the control's; the pull gives out over the shorter of its sides. */
    fun drag(localPosition: Offset, size: Size, pullPastEdges: Boolean = false) {
        if (!active) return
        val limit = min(size.width, size.height) * PullLimit
        val pull = if (pullPastEdges) {
            localPosition - Offset(
                localPosition.x.coerceIn(0f, size.width),
                localPosition.y.coerceIn(0f, size.height),
            )
        } else {
            localPosition - (if (origin == Offset.Unspecified) Offset.Zero else origin)
        }
        pullX.chase(rubberBand(pull.x, limit), TrackSpring)
        pullY.chase(rubberBand(pull.y, limit), TrackSpring)
    }

    fun release() {
        if (!active) return
        cancelPull()
        releasing = true
        fading = true
        light.chase(0f, tween(GlassOptics.GLOW_OUT_MS, easing = EaseOut))
        settle()
    }

    fun hover(entered: Boolean) {
        hovers = maxOf(0, hovers + if (entered) 1 else -1)
        hovering.chase(if (active && hovers > 0) HoverSwell else 0f, HoverSpring)
    }

    internal fun reset() {
        releasing = false
        fading = false
        hovers = 0
        scope.launch {
            try {
                lift.snapTo(0f)
                hovering.snapTo(0f)
                pullX.snapTo(0f)
                pullY.snapTo(0f)
                light.snapTo(0f)
            } catch (_: CancellationException) {
                // Another reset or a press takes over from here.
            }
        }
    }

    /** The light of the current press over a pane of [size], as LiquidGlass lights it. */
    internal fun glow(size: Size): GlassGlow {
        val amount = light.value
        if (amount <= 0f || size.isEmpty()) return GlassGlow.None
        return GlassGlow(
            center = if (origin == Offset.Unspecified) Offset(size.width / 2f, size.height / 2f) else origin,
            strength = GlassOptics.GLOW_STRENGTH * amount,
            reachPx = size.height / sqrt(2f) *
                (1f + if (fading) GlassOptics.GLOW_SPREAD * (1f - amount) else 0f),
        )
    }
}

/** A press state that follows the device's reduced-motion setting. */
@Composable
fun rememberOmniGlassPressState(): OmniGlassPressState {
    val scope = rememberCoroutineScope()
    val state = remember { OmniGlassPressState(scope) }
    // A tap lets go before the swell has risen: it rises all the way, to the snap, before falling.
    LaunchedEffect(state) {
        snapshotFlow { state.releasing && state.lift.value >= LiftSnap }
            .collect { if (it) state.settle() }
    }
    val durationScale = scope.coroutineContext[MotionDurationScale]
    LaunchedEffect(state, durationScale) {
        if (durationScale == null) state.motion = true
        else snapshotFlow { durationScale.scaleFactor != 0f }.collect { state.motion = it }
    }
    return state
}

/** Carries a press state along a modifier chain, for the glass drawn inside it. */
private class PressLink(val state: OmniGlassPressState) : Modifier.Element

internal fun Modifier.pressState(): OmniGlassPressState? =
    foldIn(null as OmniGlassPressState?) { found, element -> found ?: (element as? PressLink)?.state }

/**
 * Swells [state]'s control: by a quarter at most, and no further than [maxGrowth], stretching
 * with its pull. Deformed by nothing while motion is reduced.
 */
fun Modifier.omniGlassPress(
    state: OmniGlassPressState,
    maxGrowth: Dp = 16.dp,
): Modifier = then(PressLink(state)).pressTransform(state, PressGrowth, maxGrowth)

private fun Modifier.pressTransform(state: OmniGlassPressState, cap: Float, maxGrowth: Dp): Modifier =
    graphicsLayer {
        val live = state.motion && state.enabled
        val amount = if (live) state.effectiveLift else 0f
        val drag = if (live) state.pull else Offset.Zero
        if (size.isEmpty() || (amount == 0f && drag == Offset.Zero)) return@graphicsLayer
        val scale = 1f + min(cap, maxGrowth.toPx() / max(size.width, size.height)) * amount
        scaleX = scale * (1f + PullStretch * abs(drag.x) / size.width)
        scaleY = scale * (1f + PullStretch * abs(drag.y) / size.height)
        translationX = drag.x
        translationY = drag.y
    }

/**
 * The elastic press of a control whose presses [source] reports. Observe movement without
 * competing with click, drag, selection or scroll recognition. A finger that leaves the control,
 * or a scroll that takes the gesture, ends its pull.
 */
@Composable
fun Modifier.omniGlassPress(
    source: MutableInteractionSource,
    enabled: Boolean = true,
    pullPastEdges: Boolean = false,
    maxGrowth: Dp = 16.dp,
): Modifier {
    if (!LocalOmniGlass.current.enabled) return this
    val state = rememberOmniGlassPressState()
    state.enabled = enabled
    LaunchedEffect(state, enabled) { if (!enabled) state.reset() }
    LaunchedEffect(state, source, enabled) {
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> state.press(interaction.pressPosition)
                is PressInteraction.Release, is PressInteraction.Cancel -> state.release()
                is HoverInteraction.Enter -> state.hover(true)
                is HoverInteraction.Exit -> state.hover(false)
            }
        }
    }
    return this.then(PressLink(state))
        .pointerInput(state, enabled, pullPastEdges) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val margin = viewConfiguration.touchSlop
                try {
                    while (enabled) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val finger = change.position
                        val box = Size(size.width.toFloat(), size.height.toFloat())
                        // A finger outside the control is no longer pressing it.
                        if (finger.x < -margin || finger.y < -margin ||
                            finger.x > box.width + margin || finger.y > box.height + margin
                        ) break
                        state.drag(finger, box, pullPastEdges)
                        // The scroll beneath gets the last word on the same event.
                        val settled = awaitPointerEvent(PointerEventPass.Final)
                        if (settled.changes.any { it.id == down.id && it.isConsumed }) break
                    }
                } finally {
                    state.cancelPull()
                }
            }
        }
        .pressTransform(state, PressGrowth, maxGrowth)
}

/** The key recognizer already owns repeat, slide and cancellation. Only animate the cap. */
@Composable
fun Modifier.omniGlassPress(pressed: Boolean, enabled: Boolean = true): Modifier {
    if (!LocalOmniGlass.current.enabled) return this
    val state = rememberOmniGlassPressState()
    state.enabled = enabled
    LaunchedEffect(state, pressed, enabled) {
        when {
            !enabled -> state.reset()
            pressed -> state.press(Offset.Unspecified)
            else -> state.release()
        }
    }
    return this.then(PressLink(state)).pressTransform(state, KeyGrowth, 16.dp)
}
