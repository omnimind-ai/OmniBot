package com.rk.terminal.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rk.terminal.runtime.TerminalCommand
import com.rk.resources.drawables
import com.rk.terminal.R
import com.rk.terminal.TerminalHost
import com.rk.terminal.ui.activities.terminal.MainActivity
import com.rk.terminal.runtime.TerminalSessionFactory
import com.termux.terminal.TerminalSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/** A shell owned by the visible screen, or a PTY that a background agent reads and writes. */
enum class SessionKind { INTERACTIVE, HEADLESS }

class SessionService : Service() {
    companion object {
        private const val TAG = "SessionService"
        private const val NOTIFICATION_ID = 2048123
        private const val CHANNEL_ID = "session_service_channel"
        private const val ACTION_EXIT = "ACTION_EXIT"
        private const val DEFAULT_COLUMNS = 120
        private const val DEFAULT_ROWS = 40
        private const val DEFAULT_CELL_WIDTH = 10
        private const val DEFAULT_CELL_HEIGHT = 20
        private const val AGENT_SESSION_ID_PREFIX = "session_"

        // The service and its callers share a process and the main looper. Passive
        // lookups must neither start a service nor retain a binding to an empty one.
        private var running = WeakReference<SessionBinder>(null)

        @MainThread
        fun runningBinder(): SessionBinder? = running.get()
    }

    data class HeadlessSessionAccess(
        val sessionId: String,
        val session: TerminalSession,
        val created: Boolean,
        val outputRevision: StateFlow<Long>
    )

    data class Session(
        val terminal: TerminalSession,
        val workingMode: Int,
        val closeOnDetachedExit: Boolean = false,
        val kind: SessionKind = SessionKind.INTERACTIVE,
    )

    // Publish selection and insertion order together. Headless sessions need no UI runtime.
    data class SessionState(
        val sessions: Map<String, Session> = emptyMap(),
        val selectedId: String? = null,
    ) {
        /** The sessions the terminal screen may show. It never selects a background agent PTY. */
        val interactiveSessions: Map<String, Session>
            get() = sessions.filterValues { it.kind == SessionKind.INTERACTIVE }
    }

    private val state = MutableStateFlow(SessionState())
    private val sessions get() = state.value.sessions
    private val binder = SessionBinder()
    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    inner class SessionBinder : Binder() {
        val sessionState = state.asStateFlow()

        fun selectSession(id: String) {
            if (sessions[id]?.kind != SessionKind.INTERACTIVE) return
            state.value = state.value.copy(selectedId = id)
        }

        fun createSession(
            id: String,
            context: Context,
            workingMode: Int,
            launchCommand: TerminalCommand? = null
        ): TerminalSession {
            val setup = launchCommand?.setup == true
            val existing = sessions[id]
            if (existing != null && !setup && existing.kind == SessionKind.INTERACTIVE) {
                selectSession(id)
                return existing.terminal
            }
            // An agent PTY that reused a shell id is neither shown nor replaced by the new shell.
            val registered = if (setup) id else freeInteractiveId(id)
            val session = TerminalSessionFactory.createSession(
                context,
                HeadlessTerminalSessionClient,
                registered,
                workingMode = workingMode,
                launchCommand = launchCommand
            )
            register(registered, Session(session, workingMode, closeOnDetachedExit = setup), select = true)
            return session
        }

        private fun freeInteractiveId(id: String): String {
            if (sessions[id]?.kind != SessionKind.HEADLESS) return id
            var suffix = 2
            while ("$id-$suffix" in sessions) suffix++
            return "$id-$suffix"
        }

        fun createHeadlessSession(
            requestedId: String?,
            context: Context,
            workingMode: Int,
            sessionTitle: String? = null,
            extraEnv: Map<String, String> = emptyMap(),
            closeOnDetachedExit: Boolean = false
        ): HeadlessSessionAccess {
            val id = resolveSessionId(requestedId)
            val existing = sessions[id]
            if (existing?.workingMode == workingMode && existing.terminal.isRunning) {
                return HeadlessSessionAccess(
                    id, existing.terminal, false, HeadlessTerminalSessionClient.observe(existing.terminal)
                )
            }

            val mergedEnv = linkedMapOf(
                "OMNIBOT_HEADLESS" to "1",
                "HOME" to "/root",
                "PAGER" to "cat",
                "GIT_PAGER" to "cat"
            ).apply { putAll(extraEnv) }
            val session = TerminalSessionFactory.createSession(
                context = context,
                sessionClient = HeadlessTerminalSessionClient,
                sessionId = id,
                workingMode = workingMode,
                extraEnv = mergedEnv
            )
            session.mSessionName = sessionTitle?.trim().takeUnless { it.isNullOrEmpty() }
                ?: getString(R.string.terminal_background_session)
            // The PTY is created synchronously on the first size update.
            session.updateSize(DEFAULT_COLUMNS, DEFAULT_ROWS, DEFAULT_CELL_WIDTH, DEFAULT_CELL_HEIGHT)
            register(
                id,
                Session(session, workingMode, closeOnDetachedExit, kind = SessionKind.HEADLESS),
                select = false,
            )
            return HeadlessSessionAccess(
                id, session, true, HeadlessTerminalSessionClient.observe(session)
            )
        }

        fun getSession(id: String): TerminalSession? = sessions[id]?.terminal

        internal fun onDetachedSessionFinished(session: TerminalSession) {
            val id = sessions.entries.firstOrNull {
                it.value.closeOnDetachedExit && it.value.terminal === session
            }?.key ?: return
            terminateSession(id)
        }

        fun terminateSession(id: String) {
            val removed = sessions[id] ?: return
            val previousIndex = sessions.filterValues { it.kind == SessionKind.INTERACTIVE }.keys
                .indexOf(id).coerceAtLeast(0)
            val remaining = sessions - id
            // The neighbour that takes over is always an interactive shell, never a headless PTY.
            val otherShells = remaining.filterValues { it.kind == SessionKind.INTERACTIVE }.keys
            val selected = if (state.value.selectedId != id) state.value.selectedId
                else otherShells.elementAtOrNull(previousIndex) ?: otherShells.lastOrNull()
            state.value = SessionState(remaining, selected)
            release(removed.terminal)
            if (remaining.isEmpty()) stopEmptyService() else updateNotification()
        }

        fun terminateAllSessions() {
            releaseAll()
            stopEmptyService()
        }
    }

    private fun register(id: String, session: Session, select: Boolean) {
        val first = sessions.isEmpty()
        val previous = sessions[id]
        // A headless agent PTY is registered without becoming the session the screen displays.
        val selected = if (session.kind == SessionKind.INTERACTIVE &&
            (select || state.value.selectedId !in state.value.interactiveSessions)
        ) id else state.value.selectedId
        state.value = SessionState(sessions + (id to session), selected)
        if (previous != null) {
            // Replace a dead or incompatible shell without transiently stopping
            // the service, or selecting a background task in the visible view.
            release(previous.terminal)
        } else if (first) {
            try {
                startSessionService()
                running = WeakReference(binder)
            } catch (failure: RuntimeException) {
                binder.terminateAllSessions()
                throw failure
            }
        } else {
            updateNotification()
        }
    }

    private fun release(session: TerminalSession) {
        session.updateTerminalSessionClient(HeadlessTerminalSessionClient)
        HeadlessTerminalSessionClient.release(session)
        // A view can close before sizing creates the PTY. PID 0 is not a child.
        if (session.pid > 0) session.finishIfRunning()
    }

    private fun releaseAll() {
        val removed = sessions.values
        state.value = SessionState()
        removed.forEach { release(it.terminal) }
    }

    private fun stopEmptyService() {
        if (running.get() === binder) running.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun attachBaseContext(newBase: Context) {
        val host = newBase.applicationContext as? TerminalHost
        super.attachBaseContext(host?.terminalContext(newBase) ?: newBase)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        if (running.get() === binder) running.clear()
        releaseAll()
        super.onDestroy()
    }

    private fun startSessionService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createNotificationChannel()
        }
        val notification = createNotification()
        ContextCompat.startForegroundService(this, Intent(this, SessionService::class.java))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForegroundForAndroid14(notification)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun startForegroundForAndroid14(notification: Notification) {
        val preferredType = resolveForegroundServiceType()
        if (tryStartForeground(notification, preferredType)) {
            return
        }

        if (preferredType != ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC &&
            hasPermission(Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC) &&
            tryStartForeground(notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        ) {
            return
        }

        error("Unable to start the terminal foreground service.")
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun resolveForegroundServiceType(): Int {
        return if (hasPermission(Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE)) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun tryStartForeground(notification: Notification, foregroundServiceType: Int): Boolean {
        return try {
            startForeground(NOTIFICATION_ID, notification, foregroundServiceType)
            true
        } catch (error: RuntimeException) {
            Log.e(
                TAG,
                "Failed to start foreground service with type=$foregroundServiceType",
                error
            )
            false
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EXIT) binder.terminateAllSessions()
        // Shell processes cannot be restored after process death.
        return START_NOT_STICKY
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val exitIntent = Intent(this, SessionService::class.java).apply {
            action = ACTION_EXIT
        }
        val exitPendingIntent = PendingIntent.getService(
            this, 1, exitIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.terminal_service_title))
            .setOnlyAlertOnce(true)
            .setContentText(
                resources.getQuantityString(R.plurals.terminal_session_count, sessions.size, sessions.size)
            )
            .setSmallIcon(drawables.terminal)
            .setContentIntent(pendingIntent)
            .addAction(
                NotificationCompat.Action.Builder(
                    null,
                    getString(R.string.terminal_service_close_all),
                    exitPendingIntent
                ).build()
            )
            .setOngoing(true)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.terminal_service_title),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.terminal_channel_description)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun updateNotification() {
        val notification = createNotification()
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun resolveSessionId(requestedId: String?): String {
        val sanitizedRequestedId = sanitizeSessionId(requestedId)
        if (!sanitizedRequestedId.isNullOrEmpty()) {
            return sanitizedRequestedId
        }
        var candidate: String
        do {
            candidate = AGENT_SESSION_ID_PREFIX + java.util.UUID.randomUUID().toString().take(8)
        } while (sessions.containsKey(candidate))
        return candidate
    }

    private fun sanitizeSessionId(raw: String?): String? {
        val normalized = raw?.trim().orEmpty()
        if (normalized.isEmpty()) {
            return null
        }
        return normalized
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .take(48)
            .takeIf { it.isNotEmpty() }
    }
}
