package com.rk.terminal.ui.screens.downloader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rk.components.compose.appbars.TopBar
import com.rk.components.compose.glass.omniGlass
import com.rk.resources.strings
import com.rk.terminal.runtime.EmbeddedRuntimeInstaller
import com.rk.terminal.runtime.TerminalCommand
import com.rk.terminal.runtime.TerminalDistribution
import com.rk.terminal.ui.components.OmniActionButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Downloader(request: TerminalCommand, onReady: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var attempt by remember(request) { mutableIntStateOf(0) }
    var progress by remember(request, attempt) { mutableStateOf<Float?>(null) }
    var error by remember(request, attempt) { mutableStateOf<String?>(null) }
    val mode = request.workingMode
    val distribution = TerminalDistribution.fromWorkingMode(mode)
    LaunchedEffect(request, attempt) {
        try {
            if (TerminalDistribution.isLinuxWorkingMode(mode) &&
                !withContext(Dispatchers.IO) { EmbeddedRuntimeInstaller.isDistributionReady(context, distribution) }
            ) {
                val result = EmbeddedRuntimeInstaller.ensureRuntimeInstalled(context, distribution) { step ->
                    progress = step.progress?.toFloat()?.coerceIn(0f, 1f)
                }
                if (!result.success) {
                    error = result.message
                    return@LaunchedEffect
                }
            }
            onReady()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.localizedMessage ?: failure.javaClass.simpleName
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(stringResource(strings.terminal_title))
        Box(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
                    .omniGlass(RoundedCornerShape(22.dp)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
            ) {
                val message = error
                if (message == null) {
                    Text(
                        if (TerminalDistribution.isLinuxWorkingMode(mode)) distribution.displayName else "Android",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    val value = progress
                    if (value == null) LinearProgressIndicator() else LinearProgressIndicator(progress = { value })
                    Text(stringResource(strings.terminal_preparing), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(stringResource(strings.setup_failed, message), textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OmniActionButton(stringResource(strings.cancel), Modifier.weight(1f), onClick = onCancel)
                        OmniActionButton(stringResource(strings.terminal_retry), Modifier.weight(1f), primary = true) { attempt++ }
                    }
                }
            }
        }
    }
}
