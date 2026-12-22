// SPDX-License-Identifier: GPL-3.0-only
// See docs/third-party/flclash-NOTICE.md.
package com.rk.terminal.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalGlassBackdrop
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.LocalOmniGlassPanel
import com.rk.components.compose.glass.LocalOverlayBackdrop
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.resources.strings
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

// Main app sheet spring: mass=3, k=1000, dampingRatio=1 (ui/lib/widgets/omni_sheet_motion.dart).
private val SheetPresentationSpring = spring<Float>(dampingRatio = 1f, stiffness = 1000f / 3f)
private val SheetKeyboardEasing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)
private const val SheetDismissVelocityFactor = 0.099f
private const val SheetDismissFraction = 0.45f
private val SheetDismissMinVelocity = 700.dp

@Composable
fun OmniModalSheet(
    onDismissRequest: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalOmniGlass.current.enabled
    val extras = LocalOmniPaletteExtras.current
    val backdrop = LocalOverlayBackdrop.current ?: LocalGlassBackdrop.current
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reducedMotion = (scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f

    val presentation = remember { Animatable(0f) }
    val stretch = remember { Animatable(0f) }
    var dismissing by remember { mutableStateOf(false) }
    var pullPx by remember { mutableFloatStateOf(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(1f) }
    var sheetTopPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

    val statusTopPx = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    val rawImeDp = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val navBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val animatedImeDp by animateDpAsState(
        targetValue = (rawImeDp - navBottomDp).coerceAtLeast(0.dp),
        animationSpec = if (reducedMotion) tween(0) else tween(200, easing = SheetKeyboardEasing),
        label = "Sheet keyboard inset",
    )
    val imeBottomPx = with(density) { animatedImeDp.toPx() }
    val minDismissVelocityPx = with(density) { SheetDismissMinVelocity.toPx() }
    val maxStretchCapPx = with(density) { 100.dp.toPx() }
    val topMarginPx = with(density) { 14.dp.toPx() }

    LaunchedEffect(Unit) {
        if (reducedMotion) presentation.snapTo(1f)
        else presentation.animateTo(1f, SheetPresentationSpring)
    }

    fun dismiss() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            if (reducedMotion) {
                stretch.snapTo(0f)
                presentation.snapTo(0f)
            } else {
                launch { stretch.animateTo(0f, SheetPresentationSpring) }
                presentation.animateTo(0f, SheetPresentationSpring)
            }
            currentOnDismiss()
        }
    }

    fun computeStretchLimit(): Float = min(
        (sheetTopPx - statusTopPx - topMarginPx).coerceIn(0f, maxStretchCapPx),
        max(sheetHeightPx, 0f) * 0.25f,
    )

    fun beginDrag() {
        if (dismissing) return
        dragging = true
        scope.launch {
            stretch.stop()
            presentation.stop()
        }
        pullPx = (1f - presentation.value) * sheetHeightPx
        val limit = computeStretchLimit()
        if (stretch.value > 0f && limit > stretch.value) {
            pullPx = -limit / 0.55f * stretch.value / (limit - stretch.value)
        }
    }

    fun updateDrag(deltaPx: Float) {
        if (dismissing) return
        if (!dragging) beginDrag()
        pullPx += deltaPx
        val nextProgress = (1f - max(pullPx, 0f) / max(sheetHeightPx, 1f)).coerceIn(0.001f, 1f)
        val overshoot = max(-pullPx, 0f)
        val limit = computeStretchLimit()
        val nextStretch = if (!glass || reducedMotion || limit <= 0f) {
            0f
        } else {
            (1f - 1f / (overshoot * 0.55f / limit + 1f)) * limit
        }
        scope.launch {
            presentation.snapTo(nextProgress)
            stretch.snapTo(nextStretch)
        }
    }

    fun endDrag(velocityPx: Float) {
        if (!dragging) return
        dragging = false
        val shouldDismiss = pullPx > 0f &&
            (pullPx + velocityPx * SheetDismissVelocityFactor > sheetHeightPx * SheetDismissFraction ||
                velocityPx > minDismissVelocityPx)
        pullPx = 0f
        if (shouldDismiss) {
            dismiss()
        } else if (reducedMotion) {
            scope.launch {
                stretch.snapTo(0f)
                presentation.snapTo(1f)
            }
        } else {
            scope.launch {
                launch { stretch.animateTo(0f, SheetPresentationSpring) }
                if (presentation.value != 1f) {
                    presentation.animateTo(1f, SheetPresentationSpring)
                }
            }
        }
    }

    val scrollState = rememberScrollState()
    val nestedConnection = remember(scrollState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val dy = available.y
                if (dragging && dy != 0f) {
                    // Return to content scroll once downward pull reaches zero while scrolling up.
                    if (dy < 0f && pullPx > 0f && scrollState.maxValue > 0) {
                        val consumed = min(-dy, pullPx)
                        updateDrag(-consumed)
                        if (pullPx <= 0f) dragging = false
                        return Offset(0f, -consumed)
                    }
                    updateDrag(dy)
                    return Offset(0f, dy)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val dy = available.y
                val atTop = scrollState.value <= 0
                val fits = scrollState.maxValue == 0
                if ((atTop && dy > 0f) || (fits && dy < 0f)) {
                    updateDrag(dy)
                    return Offset(0f, dy)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!dragging) return Velocity.Zero
                endDrag(available.y)
                return available
            }
        }
    }

    Dialog(
        onDismissRequest = ::dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val progress = presentation.value.coerceIn(0f, 1f)
        val scrimColor = if (glass) {
            Color.Black.copy(alpha = 0.32f * progress)
        } else {
            extras.overlayScrim.copy(alpha = extras.overlayScrim.alpha * progress)
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Dismissible modal scrim behind the sheet.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = ::dismiss,
                    ),
            )

            val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            val surface = if (glass) {
                Modifier.omniGlass(
                    shape = shape,
                    style = GlassStyle.Alert,
                    fallback = MaterialTheme.colorScheme.surface,
                    source = backdrop,
                )
            } else {
                Modifier
                    .shadow(
                        elevation = 10.dp,
                        shape = shape,
                        ambientColor = Color.Black.copy(alpha = if (extras.isDark) 0.22f else 0.08f),
                        spotColor = Color.Black.copy(alpha = if (extras.isDark) 0.22f else 0.08f),
                    )
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            }

            Box(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(bottom = animatedImeDp)
                    .onGloballyPositioned { coords ->
                        sheetHeightPx = coords.size.height.toFloat().coerceAtLeast(1f)
                        sheetTopPx = coords.positionInWindow().y
                    }
                    .graphicsLayer {
                        val currentStretch = stretch.value.coerceAtLeast(0f)
                        val foot = size.height.coerceAtLeast(1f)
                        translationY = (1f - presentation.value) * size.height - currentStretch
                        if (currentStretch > 0f) {
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            scaleY = 1f + currentStretch / foot
                        }
                    }
                    .then(surface)
                    .navigationBarsPadding()
                    .nestedScroll(nestedConnection)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta -> updateDrag(delta) },
                        onDragStarted = { beginDrag() },
                        onDragStopped = { velocity -> endDrag(velocity) },
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = this@BoxWithConstraints.maxHeight * 0.92f),
                ) {
                    val back = stringResource(strings.terminal_back)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .semantics {
                                contentDescription = back
                                dismiss { dismiss(); true }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = ::dismiss,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(32.dp, 4.dp)
                                .background(extras.borderStrong, CircleShape),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState),
                    ) {
                        if (title != null) {
                            Text(
                                text = title,
                                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 14.dp),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 22.sp,
                            )
                        }
                        CompositionLocalProvider(LocalOmniGlassPanel provides true) { content() }
                    }
                }
            }
        }
    }
}
