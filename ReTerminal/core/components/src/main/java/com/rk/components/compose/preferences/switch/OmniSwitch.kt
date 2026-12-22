// SPDX-License-Identifier: GPL-3.0-only
package com.rk.components.compose.preferences.switch

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.OmniGlassBackdrop
import com.rk.components.compose.glass.drawGlassShadow
import com.rk.components.compose.glass.omniGlass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Controlled settings toggle with a solid track and a lifted, stretching thumb. */
@Composable
internal fun OmniSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean,
    interactionSource: MutableInteractionSource,
    modifier: Modifier = Modifier,
) {
    val position = remember { Animatable(if (checked) 1f else 0f) }
    val lift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentChecked by rememberUpdatedState(checked)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    var dragging by remember { mutableStateOf(false) }
    // A drag hands its flip over mid-travel: the rest of the way settles without overshooting.
    var dragSettle by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(position.value) }
    var tapLift by remember { mutableStateOf(false) }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val travel = with(LocalDensity.current) { 20.dp.toPx() }
    val toggleEasing = remember { CubicBezierEasing(0.175f, 0.885f, 0.32f, 1.275f) }
    val pressEasing = remember { CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f) }

    // Compose's animation clock observes the system duration scale, including zero.
    LaunchedEffect(checked, dragging, enabled) {
        if (!dragging || !enabled) {
            val linear = dragSettle
            dragSettle = false
            position.animateTo(
                if (checked) 1f else 0f,
                if (linear) tween(200, easing = LinearEasing) else tween(300, easing = toggleEasing),
            )
        }
    }
    LaunchedEffect(checked, enabled) {
        val durationScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (enabled && !dragging && durationScale > 0 &&
            abs(position.value - (if (checked) 1f else 0f)) > 0.5f
        ) {
            tapLift = true
            try {
                delay((200 * durationScale).toLong())
            } finally {
                tapLift = false
            }
        }
    }
    LaunchedEffect(pressed, dragging, tapLift, enabled) {
        lift.animateTo(
            if (enabled && (pressed || dragging || tapLift)) 1f else 0f,
            tween(150, easing = pressEasing),
        )
    }
    LaunchedEffect(enabled) {
        if (!enabled) dragging = false
    }

    Box(
        modifier = modifier
            .size(60.dp, 48.dp)
            .pointerInput(enabled, rtl, travel) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragPosition = position.value.coerceIn(0f, 1f)
                        dragging = true
                        dragSettle = true
                        scope.launch { position.stop() }
                    },
                    onDragEnd = {
                        val releasedPosition = dragPosition
                        scope.launch {
                            position.snapTo(releasedPosition)
                            dragging = false
                            if (!currentEnabled) {
                                position.snapTo(if (currentChecked) 1f else 0f)
                                return@launch
                            }
                            val next = releasedPosition >= 0.5f
                            if (next != currentChecked) currentOnCheckedChange(next)
                        }
                    },
                    onDragCancel = {
                        // A cancelled pointer restores the owner's value without toggling.
                        scope.launch {
                            position.snapTo(if (currentChecked) 1f else 0f)
                            dragging = false
                        }
                    },
                    onHorizontalDrag = { change, delta ->
                        change.consume()
                        dragPosition = (dragPosition + (if (rtl) -delta else delta) / travel)
                            .coerceIn(0f, 1f)
                    },
                )
            },
    ) {
        SwitchFace(
            along = if (dragging) dragPosition else position.value,
            lift = lift.value,
            enabled = enabled,
            focused = focused && enabled,
            rtl = rtl,
        )
    }
}

@Composable
private fun SwitchFace(along: Float, lift: Float, enabled: Boolean, focused: Boolean, rtl: Boolean) {
    val colors = MaterialTheme.colorScheme
    val on = along.coerceIn(0f, 1f)
    val stretch = sin(PI.toFloat() * on)
    val width = (24f + 10f * stretch + 16f * lift).dp
    val height = (24f - 2f * stretch + 16f * lift).dp
    val offset = (20f * (along - 0.5f)).dp
    val track = if (enabled) {
        lerp(colors.surfaceContainerHighest, colors.primary, on)
    } else {
        lerp(colors.surfaceContainerHighest.copy(alpha = 0.12f), colors.onSurface.copy(alpha = 0.12f), on)
    }
    val thumb = if (enabled) {
        lerp(colors.outline, colors.onPrimary, on)
    } else {
        lerp(colors.onSurface.copy(alpha = 0.38f), colors.surface, on)
    }
    // The lens's backdrop stays mounted while the thumb rests, so lifting it bends what is
    // under it on the first frame instead of capturing a layer mid-flight.
    val lens = LocalOmniGlass.current.enabled && enabled
    val drawTrack: @Composable () -> Unit = {
        Canvas(Modifier.fillMaxSize()) {
            val trackSize = Size(52.dp.toPx(), 32.dp.toPx())
            val origin = Offset(center.x - trackSize.width / 2, center.y - trackSize.height / 2)
            drawRoundRect(track, origin, trackSize, CornerRadius(trackSize.height / 2))
            val thumbSize = Size(width.toPx(), height.toPx())
            val thumbX = center.x + (if (rtl) -offset else offset).toPx()
            val thumbOrigin = Offset(thumbX - thumbSize.width / 2, center.y - thumbSize.height / 2)
            if (lift > 0f) {
                drawGlassShadow(
                    Outline.Rounded(
                        RoundRect(Rect(thumbOrigin, thumbSize), CornerRadius(thumbSize.height / 2)),
                    ),
                    alpha = 0.2f * lift,
                    blurRadius = 6.dp,
                    offsetY = 2.dp,
                )
            }
            if (!lens) {
                drawRoundRect(
                    lerp(thumb, Color.White, lift),
                    thumbOrigin,
                    thumbSize,
                    CornerRadius(thumbSize.height / 2),
                )
            }
            if (focused) {
                val outset = 3.dp.toPx()
                drawRoundRect(
                    colors.primary,
                    origin - Offset(outset, outset),
                    Size(trackSize.width + outset * 2, trackSize.height + outset * 2),
                    CornerRadius(trackSize.height / 2 + outset),
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
    }
    if (lens) {
        // Capture just this track while the thumb is lifted. Drag ownership stays on the outer box.
        OmniGlassBackdrop(
            modifier = Modifier.fillMaxSize(),
            background = drawTrack,
            content = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // The thumb turns into a lens as it lifts: refraction, rim and light follow it.
                    val material = Modifier.omniGlass(
                        CircleShape, GlassStyle.Lens, fallback = Color.White, opticalScale = lift,
                    )
                    Box(
                        // Keep the pane's layer stable while the thumb stretches under a finger.
                        Modifier.offset(x = offset).size(40.dp)
                            .graphicsLayer {
                                scaleX = width / 40.dp
                                scaleY = height / 40.dp
                            }
                            .then(material)
                            .background(thumb.copy(alpha = thumb.alpha * (1f - lift))),
                    )
                }
            },
        )
    } else {
        drawTrack()
    }
}
