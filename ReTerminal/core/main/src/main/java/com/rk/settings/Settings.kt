package com.rk.settings

import android.content.Context
import android.content.SharedPreferences
import com.rk.libcommons.application

object Settings {
    var terminal_font_size
        get() = Preference.getInt(key = "terminal_font_size", default = 13)
        set(value) = Preference.setInt(key = "terminal_font_size", value)

    var wallTransparency
        get() = Preference.getFloat(key = "wallTransparency", default = 0f)
        set(value) = Preference.setFloat(key = "wallTransparency", value)

    var working_Mode
        get() = Preference.getInt(key = "workingMode", default = WorkingMode.ALPINE)
        set(value) = Preference.setInt(key = "workingMode", value)

    var terminal_distribution
        get() = when (
            Preference.getInt(
                key = "terminal_distribution",
                default = WorkingMode.ALPINE
            )
        ) {
            WorkingMode.UBUNTU -> WorkingMode.UBUNTU
            else -> WorkingMode.ALPINE
        }
        set(value) = Preference.setInt(
            key = "terminal_distribution",
            value = if (value == WorkingMode.UBUNTU) WorkingMode.UBUNTU else WorkingMode.ALPINE
        )

    var input_mode
        get() = Preference.getInt(key = "input_mode", default = InputMode.DEFAULT)
        set(value) = Preference.setInt(key = "input_mode", value)

    var alpine_package_mirror
        get() = Preference.getInt(
            key = "alpine_package_mirror",
            default = AlpinePackageMirror.TSINGHUA
        )
        set(value) = Preference.setInt(key = "alpine_package_mirror", value)

    var ubuntu_package_mirror
        get() = Preference.getInt(
            key = "ubuntu_package_mirror",
            default = UbuntuPackageMirror.TSINGHUA
        )
        set(value) = Preference.setInt(key = "ubuntu_package_mirror", value)

    var custom_background_name
        get() = Preference.getString(key = "custom_bg_name", default = "No Image Selected")
        set(value) = Preference.setString(key = "custom_bg_name", value)
    var custom_font_name
        get() = Preference.getString(key = "custom_ttf_name", default = "No Font Selected")
        set(value) = Preference.setString(key = "custom_ttf_name", value)

    var blackTextColor
        get() = Preference.getBoolean(key = "blackText", default = false)
        set(value) = Preference.setBoolean(key = "blackText", value)

    var bell
        get() = Preference.getBoolean(key = "bell", default = false)
        set(value) = Preference.setBoolean(key = "bell", value)

    var vibrate
        get() = Preference.getBoolean(key = "vibrate", default = true)
        set(value) = Preference.setBoolean(key = "vibrate", value)

    var toolbar
        get() = Preference.getBoolean(key = "toolbar", default = true)
        set(value) = Preference.setBoolean(key = "toolbar", value)

    var statusBar
        get() = Preference.getBoolean(key = "statusBar", default = true)
        set(value) = Preference.setBoolean(key = "statusBar", value)

    var horizontal_statusBar
        get() = Preference.getBoolean(key = "horizontal_statusBar", default = true)
        set(value) = Preference.setBoolean(key = "horizontal_statusBar", value)

    var toolbar_in_horizontal
        get() = Preference.getBoolean(key = "toolbar_h", default = true)
        set(value) = Preference.setBoolean(key = "toolbar_h", value)

    var virtualKeys
        get() = Preference.getBoolean(key = "virtualKeys", default = true)
        set(value) = Preference.setBoolean(key = "virtualKeys", value)

    var hide_soft_keyboard_if_hwd
        get() = Preference.getBoolean(key = "force_soft_keyboard", default = true)
        set(value) = Preference.setBoolean(key = "force_soft_keyboard", value)

    var shortcuts_enabled
        get() = Preference.getBoolean(key = "shortcuts_enabled", default = true)
        set(value) = Preference.setBoolean(key = "shortcuts_enabled", value)

    fun getShortcutBinding(action: ShortcutAction): ShortcutBinding {
        val raw = Preference.getString(key = action.prefKey, default = action.default.serialize())
        return ShortcutBinding.deserialize(raw)
    }

    fun setShortcutBinding(action: ShortcutAction, binding: ShortcutBinding) {
        Preference.setString(key = action.prefKey, value = binding.serialize())
    }
}

object AlpinePackageMirror {
    const val OFFICIAL = 0
    const val TSINGHUA = 1
}

object UbuntuPackageMirror {
    const val OFFICIAL = 0
    const val TSINGHUA = 1
}

// SharedPreferences.apply() updates the process-local value synchronously.
private object Preference {
    private val prefs: SharedPreferences =
        checkNotNull(application).getSharedPreferences("Settings", Context.MODE_PRIVATE)

    private inline fun <T> read(key: String, default: T, getter: () -> T): T =
        try {
            getter()
        } catch (_: ClassCastException) {
            // A value written with a different type cannot be read by this version.
            prefs.edit().remove(key).apply()
            default
        }

    fun getBoolean(key: String, default: Boolean) = read(key, default) { prefs.getBoolean(key, default) }
    fun getInt(key: String, default: Int) = read(key, default) { prefs.getInt(key, default) }
    fun getFloat(key: String, default: Float) = read(key, default) { prefs.getFloat(key, default) }
    fun getString(key: String, default: String) = read(key, default) { prefs.getString(key, default) ?: default }

    fun setBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    fun setInt(key: String, value: Int) = prefs.edit().putInt(key, value).apply()
    fun setFloat(key: String, value: Float) = prefs.edit().putFloat(key, value).apply()
    fun setString(key: String, value: String) = prefs.edit().putString(key, value).apply()
}
