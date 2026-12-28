package cn.com.omnimind.bot.util

import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps a lock while tasks run, and lets it go when a task forgets to end.
 *
 * The lock always has a timeout. It is renewed while a task is active and there was activity
 * within [SILENCE_MS]; the next activity of a task that was silent for longer takes it again.
 * The task count and the lock change under one monitor, so a task that starts while the last
 * one ends keeps its lock.
 */
internal class TaskWakeLease(
    private val activeTasks: AtomicInteger,
    private val lock: Lock,
    private val timer: Timer,
    private val now: () -> Long,
) {
    interface Lock {
        /** Takes the lock, or extends it when it is held. */
        fun acquire(timeoutMs: Long)
        fun release()
    }

    interface Timer {
        fun schedule(delayMs: Long, task: Runnable)
        fun cancel(task: Runnable)
    }

    @Volatile
    private var lastActivity = 0L

    @Volatile
    private var expired = false

    @Volatile
    var isHeld = false
        private set

    private val renewal = Runnable { synchronized(this) { renew() } }

    fun taskStarted() {
        lastActivity = now()
        synchronized(this) {
            activeTasks.incrementAndGet()
            renew()
        }
    }

    @Synchronized
    fun taskFinished() {
        if (activeTasks.decrementAndGet() > 0) return
        activeTasks.set(0)
        renew()
    }

    /** Called for every event of a task: one timestamp, unless the lease has expired. */
    fun heartbeat() {
        lastActivity = now()
        if (expired) synchronized(this) { if (expired) renew() }
    }

    private fun renew() {
        timer.cancel(renewal)
        if (activeTasks.get() == 0) {
            expired = false
            release()
            return
        }
        // Set before the timestamp is read: a heartbeat from here on either counts below or
        // sees the flag and renews by itself.
        expired = true
        if (now() - lastActivity >= SILENCE_MS) {
            release()
            return
        }
        expired = false
        isHeld = true
        lock.acquire(TIMEOUT_MS)
        timer.schedule(RENEW_MS, renewal)
    }

    private fun release() {
        isHeld = false
        lock.release()
    }

    companion object {
        const val TIMEOUT_MS = 10 * 60_000L
        const val RENEW_MS = 5 * 60_000L

        /** Only for a task that forgot to end: one long command can be silent for many hours. */
        const val SILENCE_MS = 24 * 60 * 60_000L
    }
}
