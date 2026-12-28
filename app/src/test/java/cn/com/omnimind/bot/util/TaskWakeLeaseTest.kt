package cn.com.omnimind.bot.util

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskWakeLeaseTest {
    @Volatile
    private var time = 0L

    /** A lock that lets go by itself after its timeout, as a wake lock does. */
    private inner class FakeLock : TaskWakeLease.Lock {
        @Volatile
        var heldUntil = 0L
        var acquires = 0
        var onRelease: () -> Unit = {}
        val isHeld get() = time < heldUntil

        override fun acquire(timeoutMs: Long) {
            acquires++
            heldUntil = time + timeoutMs
        }

        override fun release() {
            onRelease()
            heldUntil = 0L
        }
    }

    private inner class FakeTimer : TaskWakeLease.Timer {
        val due = mutableMapOf<Runnable, Long>()

        override fun schedule(delayMs: Long, task: Runnable) {
            due[task] = time + delayMs
        }

        override fun cancel(task: Runnable) {
            due.remove(task)
        }
    }

    private val tasks = AtomicInteger()
    private val lock = FakeLock()
    private val timer = FakeTimer()
    private val lease = TaskWakeLease(tasks, lock, timer) { time }

    private fun advance(ms: Long, eachMinute: () -> Unit = {}) {
        val end = time + ms
        while (time < end) {
            time += MINUTE
            timer.due.filterValues { it <= time }.keys.toList().forEach {
                timer.due.remove(it)
                it.run()
            }
            eachMinute()
        }
    }

    private fun start() = lease.taskStarted()

    @Test
    fun `an active task renews the lock before its timeout`() {
        start()
        assertEquals(10 * MINUTE, lock.heldUntil)
        advance(14 * HOUR) {
            lease.heartbeat()
            assertTrue("lost at ${time / MINUTE} min", lock.isHeld)
        }
        assertEquals(1 + 14 * 12, lock.acquires)
    }

    @Test
    fun `a command that is silent for half a day keeps the lock, and only a forgotten task loses it`() {
        start()
        advance(24 * HOUR - MINUTE) { assertTrue(lock.isHeld) }
        advance(MINUTE)
        assertFalse(lock.isHeld)
        assertFalse(lease.isHeld)
        assertTrue(timer.due.isEmpty())
        assertEquals(1, tasks.get())
    }

    @Test
    fun `without a renewal the lock ends by its own timeout`() {
        start()
        time += 10 * MINUTE
        assertFalse(lock.isHeld)
    }

    @Test
    fun `activity after the lease expired takes the lock again`() {
        start()
        advance(25 * HOUR)
        assertFalse(lock.isHeld)
        lease.heartbeat()
        assertTrue(lock.isHeld)
        advance(HOUR) { assertTrue(lock.isHeld) }
    }

    @Test
    fun `a new task after the lease expired takes the lock again`() {
        start()
        advance(25 * HOUR)
        start()
        assertTrue(lock.isHeld)
        lease.taskFinished()
        assertTrue(lock.isHeld)
    }

    @Test
    fun `activity while the lease expires is not lost`() {
        start()
        time = 25 * HOUR
        lock.onRelease = {
            lock.onRelease = {}
            thread { lease.heartbeat() }.let { beat ->
                // The heartbeat has written its time and waits for the monitor, or is done.
                while (beat.state != Thread.State.BLOCKED && beat.isAlive) Thread.sleep(1)
                heartbeat = beat
            }
        }
        timer.due.keys.single().run()
        heartbeat!!.join(10_000)
        assertTrue(lock.isHeld)
    }

    private var heartbeat: Thread? = null

    @Test
    fun `heartbeats neither renew a valid lease nor take a lock without a task`() {
        lease.heartbeat()
        assertEquals(0, lock.acquires)
        start()
        repeat(100) { lease.heartbeat() }
        assertEquals(1, lock.acquires)
    }

    @Test
    fun `the lock ends with the last task`() {
        start()
        start()
        lease.taskFinished()
        assertTrue(lock.isHeld)
        lease.taskFinished()
        assertFalse(lock.isHeld)
        assertTrue(timer.due.isEmpty())
        lease.heartbeat()
        assertFalse(lock.isHeld)
        lease.taskFinished()
        assertEquals(0, tasks.get())
    }

    @Test
    fun `a task that starts while the last one ends keeps its lock`() {
        start()
        val releasing = CountDownLatch(1)
        val started = CountDownLatch(1)
        lock.onRelease = {
            releasing.countDown()
            // Room for the other thread; it gets through only when nothing guards the release.
            started.await(300, TimeUnit.MILLISECONDS)
        }
        val ending = thread { lease.taskFinished() }
        assertTrue(releasing.await(10, TimeUnit.SECONDS))
        start()
        started.countDown()
        ending.join(10_000)
        assertEquals(1, tasks.get())
        assertTrue(lock.isHeld)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
