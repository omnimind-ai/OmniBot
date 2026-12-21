package com.rk.terminal.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.LocalOmniGlassPanel
import com.rk.components.compose.glass.omniGlass
import com.rk.components.compose.glass.omniGlassPress
import com.rk.components.compose.preferences.base.LocalOmniPaletteExtras
import com.rk.resources.strings
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmniModalSheet(
    onDismissRequest: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val glass = LocalOmniGlass.current.enabled
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hide: () -> Unit = {
        scope.launch {
            state.hide()
            if (!state.isVisible) onDismissRequest()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = state,
        sheetMaxWidth = 640.dp,
        shape = shape,
        contentColor = MaterialTheme.colorScheme.onSurface,
        containerColor = if (glass) Color.Transparent else MaterialTheme.colorScheme.background,
        scrimColor = LocalOmniPaletteExtras.current.overlayScrim,
        tonalElevation = 0.dp,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        // The sheet applies its animated offset inside its modifier. Clip only the moving content.
        val surface = if (glass) Modifier.omniGlass(shape, GlassStyle.Alert) else Modifier
        BoxWithConstraints(Modifier.fillMaxWidth().then(surface).windowInsetsPadding(BottomSheetDefaults.windowInsets)) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight * 0.92f)
                    .verticalScroll(rememberScrollState()),
            ) {
                val back = stringResource(strings.terminal_back)
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier.align(Alignment.CenterHorizontally).size(72.dp, 48.dp)
                        .semantics {
                            contentDescription = back
                            dismiss { hide(); true }
                        }
                        .clickable(interactionSource = interaction, indication = null, onClick = hide),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(32.dp, 4.dp).omniGlassPress(interaction)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = .6f), CircleShape))
                }
                if (title != null) {
                    Text(
                        text = title,
                        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 16.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                CompositionLocalProvider(LocalOmniGlassPanel provides true) { content() }
            }
        }
    }
}
