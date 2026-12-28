package cn.com.omnimind.bot.plugin.official

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PatternMatcher
import cn.com.omnimind.bot.task.runtime.TaskRuntime

/** Signals that make a suspended or backed-off OmniLink poll worth retrying now:
 * the app becomes visible, a task starts, or OmniLink is installed or updated. */
internal class OmniLinkWakeSources(
    private val application: Application,
    private val wake: () -> Unit,
) {
    private val activityCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) = wake()
        override fun onActivityCreated(activity: Activity, state: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = wake()
    }

    fun register() {
        application.registerActivityLifecycleCallbacks(activityCallbacks)
        TaskRuntime.addTaskStartedListener(wake)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
            addDataSchemeSpecificPart(OMNILINK_PACKAGE, PatternMatcher.PATTERN_LITERAL)
        }
        // Both actions are protected system broadcasts, so no exported flag is needed.
        application.registerReceiver(packageReceiver, filter)
    }

    fun unregister() {
        application.unregisterActivityLifecycleCallbacks(activityCallbacks)
        TaskRuntime.removeTaskStartedListener(wake)
        application.unregisterReceiver(packageReceiver)
    }

    private companion object {
        const val OMNILINK_PACKAGE = "com.omni.omnilink"
    }
}
