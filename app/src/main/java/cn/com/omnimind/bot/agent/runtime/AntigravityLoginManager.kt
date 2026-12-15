package cn.com.omnimind.bot.agent.runtime

import android.content.Context
import android.util.Log
import com.ai.assistance.operit.terminal.TerminalManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Owns the interactive `agy acp --login` subprocess used for Google OAuth
 * authorization-code sign-in inside the embedded ReTerminal Linux container.
 */
internal class AntigravityLoginManager(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private data class ActiveLogin(
        val loginId: String,
        val process: Process,
        val authUrl: AntigravityAuthorizationUrl,
        val readerJobs: List<Job>,
    )

    private var activeLogin: ActiveLogin? = null

    suspend fun startLogin(
        config: AntigravityConfig,
        caBundlePath: String? = null,
    ): Map<String, Any?> {
        cancelLogin(null)
        val loginId = UUID.randomUUID().toString()
        val environment = antigravityLaunchEnvironment(config, caBundlePath = caBundlePath)
        val command = buildString {
            append("mkdir -p ")
            append(ANTIGRAVITY_ACP_DIR)
            append(" && export PATH=/root/.local/bin:/root/.npm-global/bin:\$PATH && exec agy acp --login --gemini-dir ")
            append(ANTIGRAVITY_GEMINI_HOME)
            append(" --app-data-dir ")
            append(ANTIGRAVITY_APP_DATA_DIR)
        }
        Log.i(TAG, "Starting Antigravity OAuth login session loginId=$loginId")
        val process = TerminalManager.getInstance(context).startLongLivedProcess(
            command = command,
            executorKey = "antigravity-oauth-login",
            redirectErrorStream = false,
            extraEnvironment = environment,
        )
        val urlDeferred = CompletableDeferred<AntigravityAuthorizationUrl>()
        val recentLines = mutableListOf<String>()

        fun handleLine(line: String) {
            if (line.isBlank()) return
            synchronized(recentLines) {
                recentLines += line
                if (recentLines.size > 20) recentLines.removeAt(0)
            }
            extractAntigravityAuthorizationUrlFromLine(line)?.let { parsed ->
                urlDeferred.complete(parsed)
            }
        }

        val stdoutJob = scope.launch {
            runCatching {
                process.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                    lines.forEach(::handleLine)
                }
            }
        }
        val stderrJob = scope.launch {
            runCatching {
                process.errorStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                    lines.forEach(::handleLine)
                }
            }
        }
        val exitWatcher = scope.launch {
            val code = runCatching { process.waitFor() }.getOrNull()
            if (!urlDeferred.isCompleted) {
                val detail = synchronized(recentLines) { recentLines.joinToString(" | ") }
                urlDeferred.completeExceptionally(
                    IllegalStateException(
                        "Antigravity sign-in exited before emitting an authorization URL" +
                            (code?.let { " (code $it)" }.orEmpty()) +
                            (if (detail.isNotBlank()) ": $detail" else "."),
                    ),
                )
            }
        }

        val authUrl = try {
            withTimeout(START_TIMEOUT_MS) { urlDeferred.await() }
        } catch (error: Throwable) {
            stdoutJob.cancel()
            stderrJob.cancel()
            exitWatcher.cancel()
            runCatching { process.destroyForcibly() }
            throw error
        }

        synchronized(lock) {
            activeLogin = ActiveLogin(
                loginId = loginId,
                process = process,
                authUrl = authUrl,
                readerJobs = listOf(stdoutJob, stderrJob, exitWatcher),
            )
        }
        return linkedMapOf(
            "loginId" to loginId,
            "authorizationUrl" to authUrl.authorizationUrl,
            "redirectUri" to authUrl.redirectUri,
        )
    }

    suspend fun submitCode(loginId: String?, rawCode: String): Map<String, Any?> {
        val session = synchronized(lock) {
            activeLogin?.takeIf { loginId.isNullOrBlank() || it.loginId == loginId }
        } ?: throw IllegalStateException("No active Antigravity sign-in session. Start sign-in again.")

        val validated = validateAntigravityLoginResponse(session.authUrl, rawCode)
            ?: throw IllegalArgumentException(
                "Invalid authorization code or callback URL. Copy the code shown after Google sign-in.",
            )

        return withContext(Dispatchers.IO) {
            try {
                OutputStreamWriter(session.process.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(validated)
                    writer.write("\n")
                    writer.flush()
                }
                val exitCode = withTimeout(SUBMIT_TIMEOUT_MS) {
                    session.process.waitFor()
                }
                if (exitCode != 0) {
                    throw IllegalStateException("Antigravity sign-in failed with exit code $exitCode.")
                }
                linkedMapOf("ok" to true, "signedIn" to true)
            } finally {
                clearSession(session)
            }
        }
    }

    fun cancelLogin(loginId: String?): Map<String, Any?> {
        val session = synchronized(lock) {
            val current = activeLogin
            if (current != null && (loginId.isNullOrBlank() || current.loginId == loginId)) {
                activeLogin = null
                current
            } else null
        }
        if (session != null) {
            session.readerJobs.forEach { it.cancel() }
            runCatching { session.process.destroyForcibly() }
        }
        return linkedMapOf("ok" to true)
    }

    private fun clearSession(session: ActiveLogin) {
        synchronized(lock) {
            if (activeLogin?.loginId == session.loginId) {
                activeLogin = null
            }
        }
        session.readerJobs.forEach { it.cancel() }
        runCatching { session.process.destroyForcibly() }
    }

    companion object {
        private const val TAG = "AntigravityLoginManager"
        private const val START_TIMEOUT_MS = 45_000L
        private const val SUBMIT_TIMEOUT_MS = 45_000L
    }
}
