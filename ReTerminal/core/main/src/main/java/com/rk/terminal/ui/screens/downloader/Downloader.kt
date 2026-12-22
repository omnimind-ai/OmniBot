package com.rk.terminal.ui.screens.downloader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rk.components.compose.appbars.TopBar
import com.rk.components.compose.glass.GlassStyle
import com.rk.components.compose.glass.omniGlass
import com.rk.resources.strings
import com.rk.terminal.runtime.TerminalCommand
import com.rk.terminal.runtime.TerminalDistribution
import com.rk.terminal.ui.activities.terminal.TerminalActivityViewModel
import com.rk.terminal.ui.components.OmniActionButton

@Composable
fun Downloader(
    request: TerminalCommand,
    controller: TerminalActivityViewModel.TerminalInstallController,
    onReady: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val uiState by controller.state.collectAsState()
    val currentOnReady by rememberUpdatedState(onReady)
    val mode = request.workingMode
    val distribution = TerminalDistribution.fromWorkingMode(mode)

    LaunchedEffect(request) {
        controller.ensureReady(context, request)
    }
    LaunchedEffect(uiState.ready, uiState.request) {
        if (uiState.ready && uiState.request === request) {
            currentOnReady()
        }
    }

    val activeState = uiState.takeIf { it.request === request }
    val error = activeState?.error
    val progress = activeState?.progress
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopBar(stringResource(strings.terminal_title), blur = false)
        Box(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .omniGlass(RoundedCornerShape(22.dp), GlassStyle.Regular)
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                AnimatedContent(
                    targetState = error,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "Downloader state",
                ) { message ->
                    if (message == null) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                text = if (TerminalDistribution.isLinuxWorkingMode(mode)) distribution.displayName else "Android",
                                style = MaterialTheme.typography.titleLarge,
                            )
                            val progressModifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                            if (progress == null) {
                                LinearProgressIndicator(
                                    modifier = progressModifier,
                                    strokeCap = StrokeCap.Round,
                                )
                            } else {
                                val animatedProgress by animateFloatAsState(
                                    targetValue = progress.coerceIn(0f, 1f),
                                    animationSpec = tween(220),
                                    label = "Downloader progress",
                                )
                                LinearProgressIndicator(
                                    progress = { animatedProgress },
                                    modifier = progressModifier,
                                    strokeCap = StrokeCap.Round,
                                )
                            }
                            Text(
                                text = stringResource(strings.terminal_preparing),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            val bannerShape = RoundedCornerShape(14.dp)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(bannerShape)
                                    .background(colors.error.copy(alpha = 0.12f), bannerShape)
                                    .border(1.dp, colors.error.copy(alpha = 0.22f), bannerShape)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = stringResource(strings.setup_failed, message),
                                    color = colors.error,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 18.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                OmniActionButton(
                                    label = stringResource(strings.cancel),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    controller.cancel()
                                    onCancel()
                                }
                                OmniActionButton(
                                    label = stringResource(strings.terminal_retry),
                                    modifier = Modifier.weight(1f),
                                    primary = true,
                                ) {
                                    controller.ensureReady(context, request, forceRetry = true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
