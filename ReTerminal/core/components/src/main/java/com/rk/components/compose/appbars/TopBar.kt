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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.icons.OmniCircleButton
import com.rk.resources.drawables
import com.rk.resources.strings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    backArrowVisible: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val glass = LocalOmniGlass.current.enabled
    val background = if (glass) Color.Transparent else MaterialTheme.colorScheme.background
    CenterAlignedTopAppBar(
        modifier = if (glass) modifier.omniGlass(RectangleShape, GlassStyle.Header) else modifier,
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
            if (backArrowVisible) {
                OmniCircleButton(
                    iconRes = drawables.ic_lucide_chevron_left,
                    contentDescription = stringResource(strings.terminal_back),
                    onClick = { dispatcher?.onBackPressed() },
                    modifier = Modifier.padding(start = 8.dp),
                    diameter = 40.dp,
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = background,
            scrolledContainerColor = background,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}
