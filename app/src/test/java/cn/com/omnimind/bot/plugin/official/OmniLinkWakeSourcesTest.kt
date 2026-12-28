package cn.com.omnimind.bot.plugin.official

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import cn.com.omnimind.bot.task.runtime.TaskRuntime
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 34], application = Application::class)
class OmniLinkWakeSourcesTest {
    private val application: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun visibleAppTaskStartAndOmniLinkInstallWakeUntilUnregistered() {
        var wakes = 0
        val sources = OmniLinkWakeSources(application) { wakes++ }
        sources.register()

        Robolectric.buildActivity(Activity::class.java).create().start()
        assertEquals("visible", 1, wakes)

        TaskRuntime.start(application, "task")
        TaskRuntime.start(application, "task")
        assertEquals("task started once", 2, wakes)

        packageBroadcast(Intent.ACTION_PACKAGE_ADDED, "com.example.other")
        assertEquals("other package", 2, wakes)
        packageBroadcast(Intent.ACTION_PACKAGE_ADDED, "com.omni.omnilink")
        packageBroadcast(Intent.ACTION_PACKAGE_REPLACED, "com.omni.omnilink")
        assertEquals("omnilink", 4, wakes)

        sources.unregister()
        TaskRuntime.finish(application, "task")
        TaskRuntime.start(application, "task")
        TaskRuntime.finish(application, "task")
        Robolectric.buildActivity(Activity::class.java).create().start()
        packageBroadcast(Intent.ACTION_PACKAGE_ADDED, "com.omni.omnilink")
        assertEquals("unregistered", 4, wakes)
    }

    private fun packageBroadcast(action: String, packageName: String) {
        application.sendBroadcast(Intent(action, Uri.fromParts("package", packageName, null)))
        shadowOf(Looper.getMainLooper()).idle()
    }
}
