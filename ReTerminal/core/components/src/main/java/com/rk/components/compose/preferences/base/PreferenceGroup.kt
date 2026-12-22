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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.LocalOmniGlassPanel
import com.rk.components.compose.glass.omniGlass

/**
 * One inset surface per section, with dividers aligned to the row titles, which start 54dp in
 * beside a leading icon. A group whose rows have no icons passes an indent of 18dp.
 *
 * [glassCard] opts out of the glass card for a plain surface. Inside a modal sheet no card is
 * drawn at all: the sheet already owns the glass behind all of its options.
 */
@Composable
fun PreferenceGroup(
    modifier: Modifier = Modifier,
    heading: String? = null,
    dividerStartIndent: Dp = 54.dp,
    glassCard: Boolean = true,
    content: @Composable () -> Unit,
) {
    val extras = LocalOmniPaletteExtras.current
    Column(modifier = modifier.fillMaxWidth()) {
        if (heading != null) {
            Text(
                text = heading,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp)
                    .semantics { this.heading() },
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W400,
                    lineHeight = 19.sp,
                ),
                color = extras.textTertiary,
            )
        }
        val shape = RoundedCornerShape(22.dp)
        val card = when {
            LocalOmniGlassPanel.current -> Modifier
            LocalOmniGlass.current.enabled && glassCard -> Modifier.omniGlass(shape, GlassStyle.Regular)
            else -> null
        }
        if (card != null) {
            Column(card) {
                DividerColumn(startIndent = dividerStartIndent, content = content)
            }
        } else {
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.surface,
                border = if (extras.isDark) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                DividerColumn(startIndent = dividerStartIndent, content = content)
            }
        }
    }
}
