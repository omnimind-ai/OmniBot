package cn.com.omnimind.bot.util

import android.app.Application
import android.os.Looper
import android.os.PowerManager
import java.time.Duration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
class TaskRuntimeSettingsLeaseTest {
    private val application = RuntimeEnvironment.getApplication()

    // The lock outlives a test, so an earlier class may have made it.
    private fun isHeld() = (
        TaskRuntimeSettings.javaClass.getDeclaredField("wakeLock").apply { isAccessible = true }
            .get(TaskRuntimeSettings) as PowerManager.WakeLock
        ).isHeld

    @Test
    fun `a task that never ends lets the CPU sleep, and its next event wakes it again`() {
        val main = shadowOf(Looper.getMainLooper())
        TaskRuntimeSettings.onTaskStarted(application)
        try {
            assertTrue(isHeld())
            main.idleFor(Duration.ofHours(12))
            assertTrue(isHeld())
            main.idleFor(Duration.ofHours(13))
            assertFalse(isHeld())
            TaskRuntimeSettings.onTaskActivity()
            assertTrue(isHeld())
        } finally {
            TaskRuntimeSettings.onTaskFinished(application)
        }
        assertFalse(isHeld())
    }

    @Test
    fun `a screen that may turn off does not let the CPU sleep during a task`() {
        TaskRuntimeSettings.setPreventSleepEnabled(application, false)
        TaskRuntimeSettings.onTaskStarted(application)
        try {
            assertTrue(isHeld())
        } finally {
            TaskRuntimeSettings.onTaskFinished(application)
            TaskRuntimeSettings.setPreventSleepEnabled(application, true)
        }
    }
}
