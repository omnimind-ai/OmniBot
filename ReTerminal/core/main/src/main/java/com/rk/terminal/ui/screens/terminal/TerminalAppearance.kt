package com.rk.terminal.ui.screens.terminal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.rk.settings.Settings
import com.rk.terminal.ui.theme.*
import com.termux.terminal.TerminalColors
import com.termux.terminal.TextStyle
import com.termux.view.TerminalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Properties

/** Only the terminal activity owns the decoded assets. Sessions can outlive this screen. */
class TerminalAppearance {
    var font by mutableStateOf(Typeface.MONOSPACE)
    var bitmap by mutableStateOf<ImageBitmap?>(null)
    var wallAlpha by mutableFloatStateOf(Settings.wallTransparency.coerceIn(0f, 1f))
    var darkText by mutableStateOf(Settings.blackTextColor)
    private var foreground = md_theme_light_onBackground.toArgb()
    private var background = md_theme_light_background.toArgb()

    suspend fun load(context: Context) {
        val (face, colors) = withContext(Dispatchers.IO) {
            val fontFile = File(context.filesDir, "font.ttf")
            val colorsFile = File(context.filesDir.parentFile, "local/colors.properties")
            val face = if (fontFile.isFile) runCatching { Typeface.createFromFile(fontFile) }.getOrNull() else null
            val colors = if (colorsFile.isFile) runCatching {
                Properties().apply { colorsFile.inputStream().use { load(it) } }
            }.getOrNull() else null
            face to colors
        }
        if (face != null) font = face
        if (colors != null) runCatching { TerminalColors.COLOR_SCHEME.updateWith(colors) }
        if (wallAlpha > 0f) loadWallpaper(context)
    }

    suspend fun loadWallpaper(
        context: Context,
        file: File = File(context.filesDir, "background")
    ): ImageBitmap? {
        val target = File(context.filesDir, "background")
        val (decoded, light) = withContext(Dispatchers.IO) {
            if (!file.isFile) return@withContext null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return@withContext null
            options.inSampleSize = wallpaperSampleSize(options.outWidth, options.outHeight)
            options.inJustDecodeBounds = false
            val image = BitmapFactory.decodeFile(file.path, options) ?: return@withContext null
            val light = isLight(image)
            if (file != target && !file.renameTo(target)) return@withContext null
            image.asImageBitmap() to light
        } ?: return null
        if (file != target) Settings.blackTextColor = light
        darkText = light
        bitmap = decoded
        return decoded
    }

    private fun isLight(image: Bitmap): Boolean {
        var luminance = 0.0
        for (x in 0..7) for (y in 0..7) {
            luminance += ColorUtils.calculateLuminance(image.getPixel(
                (2 * x + 1) * image.width / 16, (2 * y + 1) * image.height / 16
            ))
        }
        return luminance / 64 > 0.18
    }

    fun setPalette(view: TerminalView, darkTheme: Boolean) {
        val lightBackground = if (bitmap != null && wallAlpha >= 0.5f) darkText else !darkTheme
        foreground = (if (lightBackground) md_theme_light_onBackground else md_theme_dark_onBackground).toArgb()
        background = (if (lightBackground) md_theme_light_background else md_theme_dark_background).toArgb()
        applyPalette(view)
    }

    fun applyPalette(view: TerminalView) {
        val colors = view.mEmulator?.mColors?.mCurrentColors ?: return
        colors[TextStyle.COLOR_INDEX_FOREGROUND] = foreground
        colors[TextStyle.COLOR_INDEX_BACKGROUND] = background
        colors[TextStyle.COLOR_INDEX_CURSOR] = foreground
        view.invalidate()
    }
}

// Keep both the pixel count and the long edge bounded, including panoramic photos.
internal fun wallpaperSampleSize(width: Int, height: Int): Int {
    var sample = 1
    while (maxOf(width, height) / sample > 4096 ||
        (width.toLong() / sample) * (height / sample) > 3_000_000L
    ) sample *= 2
    return sample
}
