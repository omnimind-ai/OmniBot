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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun DividerColumn(startIndent: Dp, content: @Composable () -> Unit) {
    val color = LocalOmniPaletteExtras.current.rowDivider
    var positions by remember { mutableStateOf(emptyList<Int>()) }
    Layout(
        modifier = Modifier.drawBehind {
            val inset = startIndent.toPx().coerceAtMost(size.width)
            val x = if (layoutDirection == LayoutDirection.Ltr) inset else 0f
            val line = Size(size.width - inset, 0.65.dp.toPx())
            positions.forEach { y -> drawRect(color, Offset(x, y.toFloat()), line) }
        },
        content = content,
    ) { measurables, constraints ->
        val rows = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val spacing = 1.dp.roundToPx()
        val height = rows.sumOf { it.height } + spacing * (rows.size - 1).coerceAtLeast(0)
        layout(constraints.maxWidth, height) {
            val dividers = mutableListOf<Int>()
            var y = 0
            rows.forEachIndexed { index, row ->
                if (index > 0) {
                    dividers.add(y)
                    y += spacing
                }
                row.placeRelative(x = 0, y = y)
                y += row.height
            }
            positions = dividers
        }
    }
}
