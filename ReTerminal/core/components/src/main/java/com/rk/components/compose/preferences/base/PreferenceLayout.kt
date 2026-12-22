package com.rk.components.compose.preferences.base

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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.rk.components.compose.appbars.TopBar
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.OmniGlassBackdrop

/**
 * Only visible groups are composed. The page and the terminal share the same back action.
 *
 * [overlay] takes a sheet or a dialog raised from the page. Composed inside the page's capture,
 * over the bar, it frosts the scrolled list behind it; composed outside, it would inherit only
 * the shell's wallpaper.
 */
@Composable
fun PreferenceLayout(
    label: String,
    modifier: Modifier = Modifier,
    frostedBackdrop: Boolean = true,
    blur: Boolean = true,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val listState = rememberLazyListState()
    val glass = LocalOmniGlass.current.enabled
    val list: @Composable (Modifier, PaddingValues) -> Unit = { listModifier, insets ->
        LazyColumn(
            modifier = listModifier.fillMaxSize(),
            state = listState,
            // The main app's settings pages.
            contentPadding = PaddingValues(
                start = 22.dp,
                end = 22.dp,
                top = insets.calculateTopPadding() + 10.dp,
                bottom = insets.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(26.dp),
            content = content,
        )
    }
    Box(
        modifier = modifier.fillMaxSize().then(
            if (glass) Modifier else Modifier.background(MaterialTheme.colorScheme.background)
        ),
        contentAlignment = Alignment.TopCenter,
    ) {
        val page = Modifier.widthIn(max = 840.dp).fillMaxSize()
        if (glass) {
            val safe = WindowInsets.safeDrawing.asPaddingValues()
            var barHeight by remember { mutableIntStateOf(0) }
            val top = if (barHeight > 0) with(LocalDensity.current) { barHeight.toDp() }
                else safe.calculateTopPadding() + 64.dp
            // Only the list is sampled. Its top padding scrolls away beneath the stationary bar.
            OmniGlassBackdrop(
                modifier = page,
                background = {
                    list(
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                        PaddingValues(top = top, bottom = safe.calculateBottomPadding()),
                    )
                },
                content = {
                    TopBar(label, Modifier.onSizeChanged { barHeight = it.height }, frostedBackdrop = frostedBackdrop, blur = blur)
                    overlay()
                },
            )
        } else {
            Scaffold(modifier = page, topBar = { TopBar(label) }) { insets ->
                Box {
                    list(Modifier.padding(insets), PaddingValues(0.dp))
                    overlay()
                }
            }
        }
    }
}
