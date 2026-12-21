package cn.com.omnimind.bot.terminal

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.rk.settings.Settings
import com.rk.terminal.service.SessionService
import com.termux.terminal.TerminalSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object ReTerminalSessionBridge {
    private const val BIND_TIMEOUT_MS = 15_000L
    private val startupMutex = Mutex()

    suspend fun ensureHeadlessSession(
        context: Context,
        sessionId: String? = null,
        sessionTitle: String? = null,
        extraEnv: Map<String, String> = emptyMap(),
        workingMode: Int = Settings.terminal_distribution,
        closeOnDetachedExit: Boolean = false
    ): SessionService.HeadlessSessionAccess = withContext(Dispatchers.Main.immediate) {
        val appContext = context.applicationContext
        startupMutex.withLock {
            withSessionService(appContext) { binder ->
                binder.createHeadlessSession(
                    requestedId = sessionId,
                    context = appContext,
                    workingMode = workingMode,
                    sessionTitle = sessionTitle,
                    extraEnv = extraEnv,
                    closeOnDetachedExit = closeOnDetachedExit
                )
            }
        }
    }

    suspend fun getSession(
        context: Context,
        sessionId: String
    ): TerminalSession? = withContext(Dispatchers.Main.immediate) {
        SessionService.runningBinder()?.getSession(sessionId)
    }

    suspend fun sendCommand(
        target: SessionService.HeadlessSessionAccess,
        command: String
    ) = withContext(Dispatchers.Main.immediate) {
        // Preparing the command may suspend while the user closes or replaces its PTY.
        val session = target.session
        check(SessionService.runningBinder()?.getSession(target.sessionId) === session && session.pid > 0) {
            "终端会话已关闭或被替换"
        }
        val payload = if (command.endsWith("\n")) command else "$command\n"
        val bytes = payload.toByteArray(Charsets.UTF_8)
        session.write(bytes, 0, bytes.size)
    }

    suspend fun stopSession(
        context: Context,
        sessionId: String
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        val binder = SessionService.runningBinder() ?: return@withContext false
        if (binder.getSession(sessionId) == null) return@withContext false
        binder.terminateSession(sessionId)
        true
    }

    // Only a cold start needs an Android binding. By the time create returns,
    // the session owns the started foreground service, independently of its UI.
    private suspend fun <T> withSessionService(
        context: Context,
        create: (SessionService.SessionBinder) -> T
    ): T {
        SessionService.runningBinder()?.let { return create(it) }
        val ready = CompletableDeferred<SessionService.SessionBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as? SessionService.SessionBinder
                if (binder != null) ready.complete(binder) else unavailable()
            }

            override fun onServiceDisconnected(name: ComponentName?) = unavailable()
            override fun onBindingDied(name: ComponentName?) = unavailable()
            override fun onNullBinding(name: ComponentName?) = unavailable()

            private fun unavailable() {
                ready.completeExceptionally(IllegalStateException("无法连接终端服务"))
            }
        }
        try {
            val intent = Intent(context, SessionService::class.java)
            check(context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                "无法绑定终端服务"
            }
            val binder = withTimeoutOrNull(BIND_TIMEOUT_MS) { ready.await() }
                ?: error("连接终端服务超时")
            return create(binder)
        } finally {
            runCatching { context.unbindService(connection) }
        }
    }
}
