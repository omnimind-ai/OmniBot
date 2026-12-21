// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.components.compose.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign

private fun rubberBand(value: Float, limit: Float): Float =
    if (limit <= 0f) 0f else limit * (1f - 1f / (1f + abs(value) * .55f / limit)) * sign(value)

/** Observe movement without competing with click, drag, selection or scroll recognition. */
@Composable
fun Modifier.omniGlassPress(source: MutableInteractionSource, enabled: Boolean = true): Modifier {
    if (!enabled || !LocalOmniGlass.current.enabled) return this
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    var pull by remember { mutableStateOf(Offset.Zero) }
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    val translation = animateOffsetAsState(
        if (pressed && motion) pull else Offset.Zero,
        if (pressed) spring(1f, 2742f) else spring(.68f, 158f),
        label = "Glass pull",
    )
    val highlight = animateFloatAsState(
        if (pressed) 1f else if (hovered || focused) .4f else 0f,
        tween(if (pressed) 120 else 360), label = "Glass highlight",
    )
    return pointerInput(source) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            origin = down.position
            val limit = minOf(size.width, size.height) * (7f / 32f)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val delta = change.position - down.position
                    pull = Offset(rubberBand(delta.x, limit), rubberBand(delta.y, limit))
                }
            } finally {
                pull = Offset.Zero
            }
        }
    }.swell(pressed && motion, hovered && motion, translation)
        .drawWithContent {
            drawContent()
            if (highlight.value > 0f && !size.isEmpty()) {
                val point = if (origin == Offset.Unspecified) center else origin
                val light = center + (point - center) * .35f
                drawRect(Brush.radialGradient(
                    listOf(Color.White.copy(alpha = .38f * highlight.value), Color.Transparent),
                    center = light, radius = size.minDimension * .48f,
                ))
            }
        }
}

/** The key recognizer already owns repeat, slide and cancellation. Only animate the cap. */
@Composable
fun Modifier.omniGlassPress(pressed: Boolean, enabled: Boolean = true): Modifier {
    if (!enabled || !LocalOmniGlass.current.enabled ||
        rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    ) return this
    return swell(pressed, hovered = false, translation = null)
}

@Composable
private fun Modifier.swell(pressed: Boolean, hovered: Boolean, translation: State<Offset>?): Modifier {
    val amount = animateFloatAsState(
        if (pressed) 1f else if (hovered) .4f else 0f,
        if (pressed) spring(.593f, 311f) else spring(.68f, 158f),
        label = "Glass press",
    )
    return graphicsLayer {
        if (size.isEmpty()) return@graphicsLayer
        val drag = translation?.value ?: Offset.Zero
        val growth = minOf(if (translation == null) .1f else .25f, 16.dp.toPx() / size.maxDimension)
        val scale = 1f + growth * amount.value
        scaleX = scale * (1f + .5f * abs(drag.x) / size.width)
        scaleY = scale * (1f + .5f * abs(drag.y) / size.height)
        translationX = drag.x
        translationY = drag.y
    }
}
