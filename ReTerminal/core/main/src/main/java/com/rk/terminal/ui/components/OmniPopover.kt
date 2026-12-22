// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.terminal.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.LocalOmniGlassPanel
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress
import com.rk.components.compose.glass.rememberOmniGlassPressState
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.resources.drawables
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Main app popup motion constants (ui/lib/widgets/flclash/popup.dart & omni_menu.dart).
private val PopoverOpenSpring = spring<Float>(dampingRatio = 0.754f, stiffness = 400f)
private val PopoverCornerSpring = spring<Float>(dampingRatio = 0.75f, stiffness = 324f)
private val PopoverDropletSpring = spring<Float>(dampingRatio = 0.8f, stiffness = 165f)
private const val PopoverCornerDelayMs = 70L
private const val PlatterInControl = 0.41f
private val ScreenMargin = 16.dp
private val CardRadius = 24.dp
private val RowRadius = 16.dp
private val PanelPadding = 8.dp
private val RowContentPadding = 12.dp
private val RowMinHeight = 44.dp

@Immutable
private data class PopoverPlacement(
    val anchorLocal: Rect = Rect.Zero,
    val pivot: TransformOrigin = TransformOrigin(1f, 0f),
)

/**
 * Edge-aligned popup positioner matching the main app's settings dropdown:
 * aligns trailing edges and opens covering the trigger, clamped inside a 16dp viewport margin.
 */
private class OmniPopoverPositionProvider(
    private val marginPx: Int,
    private val onPlaced: (PopoverPlacement) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val preferredX = if (layoutDirection == LayoutDirection.Rtl) {
            anchorBounds.left
        } else {
            anchorBounds.right - popupContentSize.width
        }
        val maxX = max(marginPx, windowSize.width - marginPx - popupContentSize.width)
        val x = preferredX.coerceIn(marginPx, maxX)

        val maxY = max(marginPx, windowSize.height - marginPx - popupContentSize.height)
        val y = anchorBounds.top.coerceIn(marginPx, maxY)

        val localAnchor = Rect(
            left = (anchorBounds.left - x).toFloat(),
            top = (anchorBounds.top - y).toFloat(),
            right = (anchorBounds.right - x).toFloat(),
            bottom = (anchorBounds.bottom - y).toFloat(),
        )
        val width = popupContentSize.width.coerceAtLeast(1).toFloat()
        val height = popupContentSize.height.coerceAtLeast(1).toFloat()
        val pivotX = (localAnchor.center.x / width).coerceIn(0f, 1f)
        val pivotY = (localAnchor.center.y / height).coerceIn(0f, 1f)
        onPlaced(PopoverPlacement(localAnchor, TransformOrigin(pivotX, pivotY)))
        return IntOffset(x, y)
    }
}

@Stable
private class PopoverRowTracker {
    val rowBounds = mutableStateMapOf<Int, Rect>()
    var trackedIndex by mutableIntStateOf(-1)
    var panelSize by mutableStateOf(Size.Zero)
    var panelCoords: LayoutCoordinates? = null

    fun indexAt(position: Offset): Int {
        for ((index, rect) in rowBounds) {
            if (rect.contains(position)) return index
        }
        return -1
    }
}

/**
 * Anchored morphing glass popover menu matching the main app's `OmniSettingsDropdown` popover:
 * - Spring expansion from trigger bounds with delayed capsule-to-24dp corner morph
 * - Droplet spring return into trigger on dismissal
 * - Single panel-level liquid-glass elastic press with drag-across-rows selection & haptics
 * - Main-app `OmniMenuItem` metrics (44dp min height, 12dp padding, 16dp row radius, 20dp check)
 */
@Composable
internal fun <T> OmniPopover(
    expanded: Boolean,
    options: List<SettingsOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    onDismissRequest: () -> Unit,
    minWidth: Dp = 176.dp,
    maxWidth: Dp = 264.dp,
    onTriggerVisibilityChanged: (Boolean) -> Unit = {},
) {
    var mounted by remember { mutableStateOf(expanded) }
    var closing by remember { mutableStateOf(false) }
    var placement by remember { mutableStateOf(PopoverPlacement()) }
    val openProgress = remember { Animatable(0f) }
    val cornerRelax = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val reducedMotion = (scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f

    DisposableEffect(Unit) {
        onDispose { onTriggerVisibilityChanged(true) }
    }

    LaunchedEffect(expanded) {
        if (expanded) {
            mounted = true
            closing = false
            onTriggerVisibilityChanged(false)
            if (reducedMotion) {
                openProgress.snapTo(1f)
                cornerRelax.snapTo(0f)
            } else {
                openProgress.snapTo(0f)
                cornerRelax.snapTo(1f)
                val cornerJob = launch {
                    delay(PopoverCornerDelayMs)
                    cornerRelax.animateTo(0f, PopoverCornerSpring)
                }
                openProgress.animateTo(1f, PopoverOpenSpring)
                cornerJob.join()
            }
        } else if (mounted) {
            closing = true
            if (reducedMotion) {
                openProgress.snapTo(0f)
                cornerRelax.snapTo(1f)
            } else {
                val cornerJob = launch { cornerRelax.animateTo(1f, PopoverDropletSpring) }
                openProgress.animateTo(0f, PopoverDropletSpring)
                cornerJob.join()
            }
            mounted = false
            closing = false
            onTriggerVisibilityChanged(true)
        }
    }

    if (!mounted) return

    val density = LocalDensity.current
    val marginPx = with(density) { ScreenMargin.roundToPx() }
    val positionProvider = remember(marginPx) {
        OmniPopoverPositionProvider(marginPx) { placement = it }
    }
    val glass = LocalOmniGlass.current.enabled
    val extras = LocalOmniPaletteExtras.current
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val pressState = rememberOmniGlassPressState()
    val tracker = remember(options) { PopoverRowTracker() }

    val triggerDismiss: () -> Unit = {
        if (!closing) onDismissRequest()
    }
    val selectOption: (SettingsOption<T>) -> Unit = { option ->
        if (!closing) {
            val alreadySelected = option.value == selectedValue
            if (!alreadySelected) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onSelect(option.value)
            }
            onDismissRequest()
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = triggerDismiss,
        properties = PopupProperties(focusable = true, clippingEnabled = false),
    ) {
        val progress = openProgress.value
        val settled = progress.coerceIn(0f, 1f)
        val anchor = placement.anchorLocal
        val cardRadiusPx = with(density) { CardRadius.toPx() }
        val panelWidthPx = tracker.panelSize.width.coerceAtLeast(1f)
        val anchorMinor = min(anchor.width, anchor.height).coerceAtLeast(1f)
        val minScale = if (anchor.isEmpty) 0.8f else (PlatterInControl * anchorMinor / panelWidthPx).coerceIn(0.24f, 0.85f)
        val scale = lerp(minScale, 1f, progress).coerceAtLeast(0.01f)
        val animatedCornerDp = with(density) {
            val maxCorner = (tracker.panelSize.height / 2f).coerceAtLeast(cardRadiusPx)
            val cornerPx = (cardRadiusPx + panelWidthPx * 0.48f * cornerRelax.value.coerceAtLeast(0f))
                .coerceIn(cardRadiusPx, maxCorner)
            cornerPx.toDp()
        }
        val panelShape = RoundedCornerShape(animatedCornerDp)
        val contentAlpha = if (closing) {
            // Fade content out early during droplet return so the glass bead shrinks cleanly.
            ((settled - 0.55f) / 0.45f).coerceIn(0f, 1f)
        } else {
            (settled / 0.45f).coerceIn(0f, 1f)
        }
        val panelAlpha = if (closing) {
            (settled / 0.25f).coerceIn(0f, 1f)
        } else {
            (settled / 0.12f).coerceIn(0f, 1f)
        }

        val glassModifier = if (glass) {
            Modifier.omniGlass(
                shape = panelShape,
                style = GlassStyle.Menu,
                fallback = colors.surface,
                opticalScale = settled,
            )
        } else {
            Modifier
                .shadow(
                    elevation = 10.dp * settled,
                    shape = panelShape,
                    ambientColor = Color.Black.copy(alpha = if (extras.isDark) 0.18f else 0.12f),
                    spotColor = Color.Black.copy(alpha = if (extras.isDark) 0.18f else 0.12f),
                )
                .clip(panelShape)
                .background(colors.surface)
                .then(
                    if (extras.isDark) Modifier else Modifier.border(0.5.dp, colors.outlineVariant, panelShape),
                )
        }

        Box(
            modifier = Modifier
                .widthIn(min = minWidth, max = maxWidth)
                .onGloballyPositioned { coords ->
                    tracker.panelCoords = coords
                    tracker.panelSize = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = placement.pivot
                    alpha = panelAlpha
                }
                .then(if (glass) Modifier.omniGlassPress(pressState) else Modifier)
                .then(glassModifier)
                .pointerInput(options, glass, closing) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (closing) return@awaitEachGesture
                        val startIndex = tracker.indexAt(down.position)
                        var draggedAcrossRows = false
                        tracker.trackedIndex = startIndex
                        if (glass) pressState.press(down.position)
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    val endIndex = tracker.indexAt(change.position)
                                    if (draggedAcrossRows && endIndex in options.indices) {
                                        change.consume()
                                        selectOption(options[endIndex])
                                    }
                                    break
                                }
                                if (glass) {
                                    pressState.drag(
                                        change.position,
                                        Size(size.width.toFloat(), size.height.toFloat()),
                                        pullPastEdges = true,
                                    )
                                }
                                val currentIndex = tracker.indexAt(change.position)
                                if (currentIndex != tracker.trackedIndex) {
                                    draggedAcrossRows = true
                                    tracker.trackedIndex = currentIndex
                                    if (currentIndex in options.indices) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                }
                            }
                        } finally {
                            tracker.trackedIndex = -1
                            if (glass) pressState.release()
                        }
                    }
                },
        ) {
            CompositionLocalProvider(LocalOmniGlassPanel provides true) {
                Column(
                    modifier = Modifier
                        .graphicsLayer { alpha = contentAlpha }
                        .verticalScroll(rememberScrollState())
                        .padding(PanelPadding)
                        .selectableGroup(),
                ) {
                    options.forEachIndexed { index, option ->
                        val selected = option.value == selectedValue
                        val tracked = tracker.trackedIndex == index
                        OmniPopoverRow(
                            option = option,
                            selected = selected,
                            tracked = tracked,
                            panelCoords = { tracker.panelCoords },
                            onBoundsChanged = { rect -> tracker.rowBounds[index] = rect },
                            onSelect = { selectOption(option) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OmniPopoverRow(
    option: SettingsOption<*>,
    selected: Boolean,
    tracked: Boolean,
    panelCoords: () -> LayoutCoordinates?,
    onBoundsChanged: (Rect) -> Unit,
    onSelect: () -> Unit,
) {
    val extras = LocalOmniPaletteExtras.current
    val colors = MaterialTheme.colorScheme
    val glass = LocalOmniGlass.current.enabled
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // Matches OmniMenuItem in ui/lib/widgets/omni_menu.dart: pressed highlight only, no persistent selected tint.
    val pressedFill = if (extras.isDark) Color(0x40CCCCCC) else Color(0x66BCBCBC)
    val rowBackground = when {
        tracked -> pressedFill
        focused -> colors.onSurface.copy(alpha = 0.04f)
        else -> Color.Transparent
    }
    val rowShape = RoundedCornerShape(RowRadius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords: LayoutCoordinates ->
                val panel = panelCoords()
                if (panel != null && panel.isAttached && coords.isAttached) {
                    onBoundsChanged(panel.localBoundingBoxOf(coords, clipBounds = false))
                } else {
                    onBoundsChanged(coords.boundsInParent())
                }
            }
            .heightIn(min = RowMinHeight)
            .clip(rowShape)
            .background(rowBackground)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                interactionSource = source,
                indication = if (glass) null else ripple(),
                onClick = onSelect,
            )
            .padding(RowContentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = option.label,
                color = colors.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            option.description?.takeIf { it.isNotBlank() }?.let { desc ->
                Text(
                    text = desc,
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = ImageVector.vectorResource(drawables.ic_lucide_check),
                contentDescription = null,
                tint = colors.onSurface,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Spacer(Modifier.size(20.dp))
        }
    }
}
