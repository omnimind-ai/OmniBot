// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.terminal.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Main app gapped slider geometry (ui/lib/widgets/omni_slider.dart).
private val TrackHeight = 16.dp
private val ThumbHeight = 44.dp
private val ThumbRestWidth = 4.dp
private val ThumbActiveWidth = 2.dp
private val ThumbGap = 6.dp
private val InnerCornerRadius = 2.dp
private val TickRadius = 2.dp
private val LabelPadding = 8.dp
private val LabelHeight = 32.dp
private val LabelGap = 10.dp
private val LabelCornerRadius = 12.dp
private const val ActivationDurationMs = 100

/**
 * Gapped value slider matching the main app's `OmniSlider`:
 * - 16dp segmented track (8dp outer / 2dp inner corners) with 6dp gap around thumb
 * - 44dp vertical bar thumb narrowing from 4dp to 2dp over 100ms while pressed/dragged
 * - 2dp tick dots and floating inverseSurface value pill above the thumb when [steps] > 0
 */
@Composable
internal fun OmniSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    semanticLabel: String,
    semanticValue: String,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    label: String? = null,
    enabled: Boolean = true,
) {
    val divisions = if (steps > 0) steps + 1 else 0
    val range = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0f)
    val normalized = if (range <= 0f) 0f else ((value - valueRange.start) / range).coerceIn(0f, 1f)
    val isEnabled = enabled && range > 0f

    val scope = rememberCoroutineScope()
    val reducedMotion = (scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val activation = remember { Animatable(0f) }
    var active by remember { mutableStateOf(false) }

    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentOnEnd by rememberUpdatedState(onValueChangeFinished)
    val currentRange by rememberUpdatedState(valueRange)
    val currentDivisions by rememberUpdatedState(divisions)

    fun snapValue(norm: Float): Float {
        val clamped = norm.coerceIn(0f, 1f)
        val fraction = if (currentDivisions > 0) {
            (clamped * currentDivisions).roundToInt() / currentDivisions.toFloat()
        } else {
            clamped
        }
        return currentRange.start + fraction * (currentRange.endInclusive - currentRange.start)
    }

    fun stepAdjust(direction: Int) {
        if (!isEnabled) return
        val delta = 1f / (if (currentDivisions > 0) currentDivisions else 10)
        val next = snapValue(normalized + delta * direction)
        if (next != currentValue) {
            currentOnChange(next)
            currentOnEnd()
        }
    }

    LaunchedEffect(active, isEnabled) {
        val target = if (isEnabled && active) 1f else 0f
        if (reducedMotion) activation.snapTo(target)
        else activation.animateTo(target, tween(ActivationDurationMs, easing = LinearEasing))
    }

    val colors = MaterialTheme.colorScheme
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.bodyMedium.copy(
        fontWeight = FontWeight.SemiBold,
        color = colors.inverseOnSurface,
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(ThumbHeight)
            .semantics {
                contentDescription = semanticLabel
                stateDescription = semanticValue
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps)
                if (isEnabled) {
                    setProgress { target ->
                        val clamped = target.coerceIn(valueRange.start, valueRange.endInclusive)
                        val norm = if (range <= 0f) 0f else (clamped - valueRange.start) / range
                        val snapped = snapValue(norm)
                        if (snapped != currentValue) {
                            currentOnChange(snapped)
                            currentOnEnd()
                            true
                        } else {
                            false
                        }
                    }
                }
            }
            .onKeyEvent { event ->
                if (!isEnabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val towardEnd = if (rtl) -1 else 1
                when (event.key) {
                    Key.DirectionRight -> { stepAdjust(towardEnd); true }
                    Key.DirectionLeft -> { stepAdjust(-towardEnd); true }
                    else -> false
                }
            }
            .focusable(enabled = isEnabled, interactionSource = interactionSource)
            .pointerInput(isEnabled, rtl, valueRange, divisions) {
                if (!isEnabled) return@pointerInput
                val insetPx = ThumbRestWidth.toPx() / 2f
                fun normAt(x: Float): Float {
                    val extent = size.width - insetPx * 2f
                    if (extent <= 0f) return 0f
                    val t = (x - insetPx) / extent
                    return if (rtl) 1f - t else t
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    active = true
                    var changed = false
                    fun updateAt(x: Float) {
                        val next = snapValue(normAt(x))
                        if (next != currentValue) {
                            currentOnChange(next)
                            changed = true
                        }
                    }
                    updateAt(down.position.x)
                    var committed = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed && change.pressed) break
                            if (!change.pressed) {
                                updateAt(change.position.x)
                                change.consume()
                                committed = true
                                break
                            }
                            if (change.position != change.previousPosition) {
                                change.consume()
                                updateAt(change.position.x)
                            }
                        }
                    } finally {
                        active = false
                        if (committed || changed) {
                            currentOnEnd()
                        }
                    }
                }
            },
    ) {
        val ltr = !rtl
        val trackHeightPx = TrackHeight.toPx()
        val thumbHeightPx = ThumbHeight.toPx()
        val restWidthPx = ThumbRestWidth.toPx()
        val activeWidthPx = ThumbActiveWidth.toPx()
        val gapPx = ThumbGap.toPx()
        val outerRadiusPx = trackHeightPx / 2f
        val innerRadiusPx = InnerCornerRadius.toPx()
        val tickRadiusPx = TickRadius.toPx()
        val insetPx = restWidthPx / 2f
        val top = (size.height - trackHeightPx) / 2f
        val bottom = top + trackHeightPx
        val travel = (size.width - insetPx * 2f).coerceAtLeast(0f)
        val x = insetPx + travel * (if (ltr) normalized else 1f - normalized)

        val activeColor = if (isEnabled) colors.primary else colors.onSurface.copy(alpha = 0.38f)
        val inactiveColor = if (isEnabled) colors.secondaryContainer else colors.onSurface.copy(alpha = 0.12f)
        val leftColor = if (ltr) activeColor else inactiveColor
        val rightColor = if (ltr) inactiveColor else activeColor

        val act = activation.value.coerceIn(0f, 1f)
        val thumbWidthPx = restWidthPx + (activeWidthPx - restWidthPx) * act
        val leftEnd = x - thumbWidthPx / 2f - gapPx
        val rightStart = x + thumbWidthPx / 2f + gapPx

        if (leftEnd > 0f) {
            drawTrackSegment(
                rect = Rect(0f, top, leftEnd, bottom),
                color = leftColor,
                leftRadius = outerRadiusPx,
                rightRadius = innerRadiusPx,
            )
        }
        if (rightStart < size.width) {
            drawTrackSegment(
                rect = Rect(rightStart, top, size.width, bottom),
                color = rightColor,
                leftRadius = innerRadiusPx,
                rightRadius = outerRadiusPx,
            )
        }

        if (divisions > 0) {
            val activeTick = if (isEnabled) colors.onPrimary else colors.inverseOnSurface
            val inactiveTick = if (isEnabled) colors.onSecondaryContainer else colors.onSurface
            for (i in 0..divisions) {
                val tickX = insetPx + travel * (i / divisions.toFloat())
                if (tickX > leftEnd - tickRadiusPx && tickX < rightStart + tickRadiusPx) continue
                val isLeft = tickX < x
                drawCircle(
                    color = if (isLeft == ltr) activeTick else inactiveTick,
                    radius = tickRadiusPx,
                    center = Offset(tickX, size.height / 2f),
                )
            }
        }

        drawRoundRect(
            color = activeColor,
            topLeft = Offset(x - thumbWidthPx / 2f, (size.height - thumbHeightPx) / 2f),
            size = Size(thumbWidthPx, thumbHeightPx),
            cornerRadius = CornerRadius(thumbWidthPx / 2f),
        )

        if (focused) {
            val outset = 3.dp.toPx()
            drawRoundRect(
                color = colors.primary,
                topLeft = Offset(-outset, -outset),
                size = Size(size.width + outset * 2f, size.height + outset * 2f),
                cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        if (divisions > 0 && label != null && act > 0f) {
            val measured = textMeasurer.measure(text = label, style = labelStyle)
            val padPx = LabelPadding.toPx()
            val pillHeightPx = LabelHeight.toPx()
            val gapAbovePx = LabelGap.toPx()
            val pillWidthPx = measured.size.width + padPx * 2f
            val pillLeft = (x - pillWidthPx / 2f).coerceIn(0f, (size.width - pillWidthPx).coerceAtLeast(0f))
            val pillTop = -gapAbovePx - pillHeightPx
            val pivot = Offset(pillLeft + pillWidthPx / 2f, pillTop + pillHeightPx)
            scale(scaleX = act, scaleY = act, pivot = pivot) {
                drawRoundRect(
                    color = colors.inverseSurface,
                    topLeft = Offset(pillLeft, pillTop),
                    size = Size(pillWidthPx, pillHeightPx),
                    cornerRadius = CornerRadius(LabelCornerRadius.toPx()),
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        pillLeft + padPx,
                        pillTop + (pillHeightPx - measured.size.height) / 2f,
                    ),
                )
            }
        }
    }
}

private fun DrawScope.drawTrackSegment(
    rect: Rect,
    color: Color,
    leftRadius: Float,
    rightRadius: Float,
) {
    if (rect.width <= 0f) return
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                rect = rect,
                topLeft = CornerRadius(leftRadius),
                bottomLeft = CornerRadius(leftRadius),
                topRight = CornerRadius(rightRadius),
                bottomRight = CornerRadius(rightRadius),
            ),
        )
    }
    drawPath(path, color = color)
}
