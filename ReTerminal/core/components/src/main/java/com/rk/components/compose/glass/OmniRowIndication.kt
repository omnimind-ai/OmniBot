// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.components.compose.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.hypot

// OmniSettingsTile's InkWell: a 6% splash and a 3% highlight, both in accentPrimary.
private const val SplashAlpha = 0.06f
private const val HighlightAlpha = 0.03f
private const val FadeInMs = 75
private const val SpreadMs = 225
private const val FadeOutMs = 225
private const val CancelMs = 75
private const val HighlightMs = 200

/**
 * The row feedback of the main app's settings: light enough not to distort a glass row, with no
 * ripple ring and nothing at all on hover or focus. The row clips it, as a group rounds its rows.
 */
class OmniRowIndication(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        Pressed(color, interactionSource)

    override fun equals(other: Any?): Boolean = other is OmniRowIndication && other.color == color

    override fun hashCode(): Int = color.hashCode()

    private class Pressed(
        private val color: Color,
        private val source: InteractionSource,
    ) : Modifier.Node(), DrawModifierNode {
        private val highlight = Animatable(0f)
        private val spread = Animatable(0f)
        private val ink = Animatable(0f)
        private var center by mutableStateOf(Offset.Unspecified)

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> down(interaction.pressPosition)
                        is PressInteraction.Release -> up(cancelled = false)
                        is PressInteraction.Cancel -> up(cancelled = true)
                        else -> Unit
                    }
                }
            }
        }

        private fun down(at: Offset) {
            center = at
            highlight.fade(1f, tween(HighlightMs))
            ink.fade(1f, tween(FadeInMs))
            spread.fade(1f, tween(SpreadMs, easing = EaseOutCubic))
        }

        private fun up(cancelled: Boolean) {
            highlight.fade(0f, tween(HighlightMs))
            if (cancelled) spread.fade(1f, tween(CancelMs))
            ink.fade(0f, tween(if (cancelled) CancelMs else FadeOutMs))
        }

        private fun Animatable<Float, AnimationVector1D>.fade(target: Float, spec: AnimationSpec<Float>) {
            coroutineScope.launch {
                try {
                    animateTo(target, spec)
                } catch (_: CancellationException) {
                    // A newer press or release takes the ink from here.
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val wash = highlight.value
            val alpha = ink.value
            val reach = if (center.isSpecified) {
                // The splash reaches to the farthest corner, which the row's size decides.
                hypot(maxOf(center.x, size.width - center.x), maxOf(center.y, size.height - center.y))
            } else 0f
            val radius = reach * spread.value
            if (wash <= 0f && alpha <= 0f) return
            clipRect {
                if (wash > 0f) drawRect(color.copy(alpha = HighlightAlpha * wash))
                if (alpha > 0f && radius > 1f && center.isSpecified) {
                    drawRect(
                        Brush.radialGradient(
                            0f to color.copy(alpha = SplashAlpha * alpha),
                            .7f to color.copy(alpha = SplashAlpha * alpha * .85f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                    )
                }
            }
        }
    }
}
