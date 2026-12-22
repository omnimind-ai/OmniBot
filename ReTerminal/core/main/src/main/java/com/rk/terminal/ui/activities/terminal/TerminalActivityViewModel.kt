package com.rk.terminal.ui.activities.terminal

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rk.terminal.runtime.EmbeddedRuntimeInstaller
import com.rk.terminal.runtime.TerminalCommand
import com.rk.terminal.runtime.TerminalDistribution
import com.rk.terminal.ui.screens.terminal.TerminalAppearance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Outlives configuration changes, so a rotated screen shares the decoded appearance and any
 * runtime installation that its previous instance started.
 */
class TerminalActivityViewModel : ViewModel() {
    val appearance = TerminalAppearance()
    val installController = TerminalInstallController(viewModelScope)
    private var appearanceLoaded = false

    fun ensureAppearanceLoaded(context: Context) {
        if (appearanceLoaded) return
        appearanceLoaded = true
        viewModelScope.launch { appearance.load(context.applicationContext) }
    }

    override fun onCleared() {
        installController.cancel()
        super.onCleared()
    }

    /**
     * Prepares a terminal environment on [scope] instead of a composition. Cancelling the
     * installation midway discards an extracted rootfs, so it must not follow a rotating screen.
     * All methods are confined to the main thread, like [scope].
     */
    class TerminalInstallController(
        private val scope: CoroutineScope,
        private val isReady: (Context, TerminalDistribution.Spec) -> Boolean =
            EmbeddedRuntimeInstaller::isDistributionReady,
        private val install: suspend (
            Context,
            TerminalDistribution.Spec,
            suspend (EmbeddedRuntimeInstaller.RuntimeInstallProgress) -> Unit,
        ) -> EmbeddedRuntimeInstaller.InstallStatus = EmbeddedRuntimeInstaller::ensureRuntimeInstalled,
    ) {
        data class InstallUiState(
            val request: TerminalCommand? = null,
            val progress: Float? = null,
            val error: String? = null,
            val ready: Boolean = false,
        )

        private val mutableState = MutableStateFlow(InstallUiState())
        val state: StateFlow<InstallUiState> = mutableState.asStateFlow()

        private var job: Job? = null
        // Identifies the attempt that may still publish, including from an installer thread.
        private var attempt = 0

        /**
         * Resolves to [InstallUiState.ready], or to an [InstallUiState.error] that only an explicit
         * [forceRetry] repeats. A call for the request that is already being prepared, ready or
         * failed joins it: a recreated screen must never restart an extraction.
         */
        fun ensureReady(context: Context, request: TerminalCommand, forceRetry: Boolean = false) {
            if (!forceRetry && sameRequest(mutableState.value.request, request)) {
                // Publish the instance the current screen holds so it can match the state by identity.
                mutableState.update { it.copy(request = request) }
                return
            }
            job?.cancel()
            val currentAttempt = ++attempt
            mutableState.value = InstallUiState(request = request)
            val appContext = context.applicationContext
            job = scope.launch {
                try {
                    if (TerminalDistribution.isLinuxWorkingMode(request.workingMode)) {
                        val distribution = TerminalDistribution.fromWorkingMode(request.workingMode)
                        val installed = withContext(Dispatchers.IO) { isReady(appContext, distribution) }
                        if (!installed) {
                            val status = install(appContext, distribution) { step ->
                                val value = step.progress?.toFloat()?.coerceIn(0f, 1f)
                                publish(currentAttempt) { it.copy(progress = value) }
                            }
                            if (!status.success) {
                                publish(currentAttempt) { it.copy(error = status.message) }
                                return@launch
                            }
                        }
                    }
                    publish(currentAttempt) { it.copy(progress = 1f, ready = true) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    val message = failure.localizedMessage ?: failure.javaClass.simpleName
                    publish(currentAttempt) { it.copy(error = message) }
                }
            }
        }

        /** Abandons the active preparation and forgets its result. */
        fun cancel() {
            attempt++
            job?.cancel()
            job = null
            mutableState.value = InstallUiState()
        }

        /** Forgets a finished preparation once its session exists, so the next request checks again. */
        fun clearIfMatches(request: TerminalCommand) {
            if (!sameRequest(mutableState.value.request, request)) return
            cancel()
        }

        private inline fun publish(attempt: Int, transform: (InstallUiState) -> InstallUiState) {
            if (this.attempt == attempt) mutableState.update(transform)
        }

        // TerminalCommand has no equality: a restored request matches the one it was saved from.
        private fun sameRequest(first: TerminalCommand?, second: TerminalCommand?): Boolean =
            first === second || (first != null && second != null &&
                first.workingMode == second.workingMode &&
                first.setup == second.setup &&
                first.newSession == second.newSession)
    }
}
