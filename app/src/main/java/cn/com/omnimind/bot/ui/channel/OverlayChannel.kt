package cn.com.omnimind.bot.ui.channel

import android.content.Context
import android.os.Handler
import android.os.Looper
import cn.com.omnimind.baselib.util.OmniLog
import cn.com.omnimind.bot.agent.AgentWorkspaceManager
import cn.com.omnimind.uikit.loader.cat.DraggableBallInstance
import cn.com.omnimind.uikit.loader.cat.PetSelection
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

class OverlayChannel {

    private val TAG = "OverlayChannel"
    private val CHANNEL = "cn.com.omnimind.bot/overlay"
    private val PREFS_NAME = "OmnibotSettings"
    private val KEY_PET_OVERLAY_VISIBLE = "pet_overlay_visible"

    private var methodChannel: MethodChannel? = null
    private var appContext: Context? = null

    fun onCreate(context: Context) {
        appContext = context.applicationContext
        DraggableBallInstance.initialize(context)
    }

    fun setChannel(flutterEngine: FlutterEngine) {
        methodChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
        methodChannel?.setMethodCallHandler { call, result ->
            handleMethodCall(call, result)
        }
    }

    private fun handleMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "showMessage" -> {
                try {
                    val message = call.argument<String>("message") ?: ""
                    // 尝试显示消息，如果控件未初始化，则等待并重试
                    showMessageWithRetry(message, result, maxRetries = 5, retryDelayMs = 100L)
                } catch (e: Exception) {
                    OmniLog.e(TAG, "showMessage failed: ${e.message}", e)
                    result.error("SHOW_MESSAGE_FAILED", e.message, null)
                }
            }
            "setPetOverlayImagePath" -> {
                try {
                    val path = call.argument<String>("path")?.trim().orEmpty()
                    val selectedId = call.argument<String>("selectedId")?.trim().orEmpty()
                    setPetOverlayImagePath(path, selectedId)
                    result.success(true)
                } catch (e: Exception) {
                    OmniLog.e(TAG, "setPetOverlayImagePath failed: ${e.message}", e)
                    result.error("SET_PET_IMAGE_FAILED", e.message, null)
                }
            }
            "playPetAction" -> {
                val action = call.argument<String>("action")?.trim().orEmpty()
                val loop = call.argument<Boolean>("loop") ?: true
                result.success(DraggableBallInstance.playPetAction(action, loop))
            }
            "showPetOverlay" -> {
                showPetOverlay(result)
            }
            "hidePetOverlay" -> {
                hidePetOverlay(result)
            }
            "isPetOverlayShowing" -> {
                result.success(DraggableBallInstance.isShowing())
            }
            "getPetOverlayState" -> {
                result.success(getPetOverlayState())
            }
            else -> {
                result.notImplemented()
            }
        }
    }

    fun clear() {
        methodChannel?.setMethodCallHandler(null)
        methodChannel = null
    }

    private fun setPetOverlayImagePath(path: String, selectedId: String) {
        val context = appContext ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selection = PetSelection.resolve(selectedId, path)
        require(path.isBlank() || path == "__builtin_xiaowan__" || selection != PetSelection.DEFAULT) {
            "Pet image is unavailable"
        }
        prefs.edit()
            .putString(PetSelection.PATH_KEY, selection.path)
            .putString(PetSelection.ID_KEY, selection.id)
            .apply()
        DraggableBallInstance.refreshPetAppearance()
    }

    private fun showPetOverlay(result: MethodChannel.Result) {
        val context = appContext
        Handler(Looper.getMainLooper()).post {
            try {
                val shown = DraggableBallInstance.loadBall()
                context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    ?.edit()
                    ?.putBoolean(KEY_PET_OVERLAY_VISIBLE, shown)
                    ?.apply()
                result.success(shown)
            } catch (e: Exception) {
                OmniLog.e(TAG, "showPetOverlay failed: ${e.message}", e)
                result.error("SHOW_PET_FAILED", e.message, null)
            }
        }
    }

    private fun hidePetOverlay(result: MethodChannel.Result) {
        val context = appContext
        Handler(Looper.getMainLooper()).post {
            try {
                DraggableBallInstance.destroy()
                context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    ?.edit()
                    ?.putBoolean(KEY_PET_OVERLAY_VISIBLE, false)
                    ?.apply()
                result.success(true)
            } catch (e: Exception) {
                OmniLog.e(TAG, "hidePetOverlay failed: ${e.message}", e)
                result.error("HIDE_PET_FAILED", e.message, null)
            }
        }
    }

    private fun getPetOverlayState(): Map<String, Any?> {
        val context = appContext ?: return mapOf(
            "showing" to DraggableBallInstance.isShowing(),
            "selectedPath" to "",
            "selectedId" to PetSelection.DEFAULT.id
        )
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val workspaceManager = AgentWorkspaceManager(context)
        workspaceManager.ensureRuntimeDirectories()
        val selection = PetSelection.resolve(
            prefs.getString(PetSelection.ID_KEY, null),
            prefs.getString(PetSelection.PATH_KEY, null)
        )
        return mapOf(
            "showing" to DraggableBallInstance.isShowing(),
            "selectedPath" to selection.path,
            "selectedId" to selection.id,
            "visiblePreference" to prefs.getBoolean(KEY_PET_OVERLAY_VISIBLE, false),
            "workspaceRootPath" to AgentWorkspaceManager.androidRootPath(context),
            "shellWorkspaceRootPath" to AgentWorkspaceManager.SHELL_ROOT_PATH,
            "petsDirectoryPath" to workspaceManager.petsRoot().absolutePath
        )
    }

    /**
     * 带重试机制的消息显示
     */
    private fun showMessageWithRetry(
        message: String,
        result: MethodChannel.Result,
        maxRetries: Int,
        retryDelayMs: Long,
        currentRetry: Int = 0
    ) {
        val instance = DraggableBallInstance.getInstance()
        if (instance == null) {
            if (currentRetry < maxRetries) {
                Handler(Looper.getMainLooper()).postDelayed({
                    showMessageWithRetry(message, result, maxRetries, retryDelayMs, currentRetry + 1)
                }, retryDelayMs)
            } else {
                //这里设置了1秒钟的重试，若1秒钟控件未初始化则记录。并抛出异常。
                OmniLog.e(TAG, "DraggableBallInstance is null after $maxRetries retries, overlay may not be initialized")
                result.error("OVERLAY_NOT_INITIALIZED", "Overlay is not initialized after retries", null)
            }
            return
        }
        //在4秒内快速结束并启动时，为了下次启动时防止上次异步定时器及动画未播放完成就隐藏，调用该方法直接停止定时器及动画
        instance.collapseNotChangeState()
        // overlay 已初始化，显示消息
        Handler(Looper.getMainLooper()).post {
            try {
                DraggableBallInstance.message(message)
                result.success(true)
            } catch (e: Exception) {
                OmniLog.e(TAG, "Failed to show message: ${e.message}", e)
                result.error("SHOW_MESSAGE_FAILED", e.message, null)
            }
        }
    }
}
