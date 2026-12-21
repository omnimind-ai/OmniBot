package cn.com.omnimind.bot.webchat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import cn.com.omnimind.bot.activity.AppIconManager
import cn.com.omnimind.bot.activity.AppIconVariant
import io.ktor.http.ContentType
import java.io.ByteArrayOutputStream
import java.io.File

data class WebChatAvatarPayload(
    val bytes: ByteArray,
    val contentType: ContentType
)

/**
 * Resolves the same Agent avatar currently selected by the Flutter UI.
 *
 * Flutter's legacy SharedPreferences API stores prefixed keys in
 * `FlutterSharedPreferences`. Preset images already ship in Flutter's APK asset
 * bundle, while cropped custom avatars live under the app-private support
 * directory. WebChat therefore reuses both sources without packaging another
 * copy of the avatar resources.
 */
class WebChatAvatarService(private val context: Context) {

    fun load(): WebChatAvatarPayload {
        val preferences = context.getSharedPreferences(
            FLUTTER_SHARED_PREFERENCES,
            Context.MODE_PRIVATE
        )
        val customPath = runCatching {
            preferences.getString(CUSTOM_AVATAR_KEY, null)?.trim().orEmpty()
        }.getOrDefault("")
        resolveCustomAvatar(customPath)?.let { return it }

        val rawPresetIndex = runCatching {
            preferences.getLong(PRESET_AVATAR_KEY, 0L)
        }.getOrDefault(0L)
        val index = normalizePresetIndex(rawPresetIndex)
        val variant = runCatching {
            preferences.getString(AppIconManager.KEY_APP_ICON_VARIANT, null)
        }.getOrNull()
        val assetPath = presetAssetPath(index, variant)
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        return WebChatAvatarPayload(
            bytes = if (index == 0) cropAppIcon(bytes) else bytes,
            contentType = ContentType.Image.PNG
        )
    }

    // Match AgentAvatarCircle's 432 / 268 scale for the launcher artwork.
    private fun cropAppIcon(bytes: ByteArray): ByteArray {
        val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        val size = minOf(source.width, source.height) * 268 / 432
        if (size == 0) return bytes
        val crop = Bitmap.createBitmap(
            source, (source.width - size) / 2, (source.height - size) / 2, size, size
        )
        val output = ByteArrayOutputStream()
        return if (crop.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else bytes
    }

    private fun resolveCustomAvatar(path: String): WebChatAvatarPayload? {
        if (path.isBlank()) return null
        val file = File(path)
        val managedDirectory = File(context.filesDir, CUSTOM_AVATAR_DIRECTORY)
        if (!isManagedCustomAvatar(file, managedDirectory) || !file.isFile) return null
        return runCatching {
            WebChatAvatarPayload(
                bytes = file.readBytes(),
                contentType = ContentType.Image.PNG
            )
        }.getOrNull()
    }

    companion object {
        private const val FLUTTER_SHARED_PREFERENCES = "FlutterSharedPreferences"
        private const val PRESET_AVATAR_KEY = "flutter.agentAvatarIndex"
        private const val CUSTOM_AVATAR_KEY = "flutter.agentAvatarCustomImagePath"
        private const val CUSTOM_AVATAR_DIRECTORY = "agent_avatars"

        internal fun presetAssetPath(index: Int, iconVariant: String?): String {
            if (index != 0) return "flutter_assets/assets/avatar/default_avatar${index + 1}.png"
            val variant = AppIconVariant.fromStorageValue(iconVariant)
            return "flutter_assets/assets/common/app_icon_${variant.storageValue}.png"
        }

        internal fun normalizePresetIndex(index: Long): Int {
            return if (index in 0L..5L) index.toInt() else 0
        }

        internal fun isManagedCustomAvatar(file: File, managedDirectory: File): Boolean {
            return runCatching {
                file.canonicalFile.parentFile == managedDirectory.canonicalFile
            }.getOrDefault(false)
        }
    }
}
