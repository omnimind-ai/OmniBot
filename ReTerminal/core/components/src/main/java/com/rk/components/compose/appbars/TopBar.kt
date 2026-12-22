package com.rk.components.compose.appbars

/*
 * Copyright 2021, Lawnchair.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.GlassOptics
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.OmniTopBarBackdrop
import com.rk.components.compose.icons.OmniCircleButton
import com.rk.resources.drawables
import com.rk.resources.strings

/**
 * The page's bar: 64dp and the status bar, its title centered. Over glass it floats on
 * [OmniTopBarBackdrop], whose frost and veil reach 16dp below the bar and feather out to nothing;
 * [blur] leaves out the frost over a surface that cannot be captured, such as a terminal.
 * Without glass the bar is a plain surface; over glass with [frostedBackdrop] off it is bare.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    backArrowVisible: Boolean = true,
    frostedBackdrop: Boolean = true,
    blur: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val glass = LocalOmniGlass.current.enabled
    val frosted = glass && frostedBackdrop
    val background = if (glass) Color.Transparent else MaterialTheme.colorScheme.background
    Box(modifier.fillMaxWidth()) {
        if (frosted) {
            OmniTopBarBackdrop(
                // Measured 16dp taller than the bar, the frost reports only the bar's own height.
                Modifier.matchParentSize().layout { measurable, constraints ->
                    val reach = GlassOptics.TOP_BAR_FADE_OVERFLOW_DP.dp.roundToPx()
                    val placeable = measurable.measure(
                        Constraints(
                            minWidth = constraints.maxWidth,
                            maxWidth = constraints.maxWidth,
                            minHeight = constraints.maxHeight + reach,
                            maxHeight = constraints.maxHeight + reach,
                        ),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
                },
                blur = blur,
            )
        }
        // A wrapping child, which decides the box's height for the backdrop to match.
        CenterAlignedTopAppBar(
            modifier = Modifier.fillMaxWidth(),
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            actions = { Row(Modifier.padding(end = 8.dp), content = actions) },
            navigationIcon = {
                // A 72dp leading area: the 48dp target sits 12dp in, its center at 36dp, as the
                // main app's CommonAppBar places it.
                if (backArrowVisible) Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(12.dp))
                    OmniCircleButton(
                        iconRes = drawables.ic_lucide_chevron_left,
                        contentDescription = stringResource(strings.terminal_back),
                        onClick = { dispatcher?.onBackPressed() },
                        diameter = 40.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = background,
                scrolledContainerColor = background,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
        )
    }
}
