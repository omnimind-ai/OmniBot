package com.rk.terminal.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.navigation.NavHostController
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.components.compose.preferences.base.PreferenceLayout
import com.rk.resources.drawables
import com.rk.resources.strings
import com.rk.settings.AlpinePackageMirror
import com.rk.settings.InputMode
import com.rk.settings.Settings
import com.rk.settings.UbuntuPackageMirror
import com.rk.settings.WorkingMode
import com.rk.terminal.runtime.AlpineRepositoryManager
import com.rk.terminal.runtime.ProotSeccompCompatibility
import com.rk.terminal.runtime.ProotSeccompCompatibility.Mode
import com.rk.terminal.runtime.TerminalDistribution
import com.rk.terminal.runtime.UbuntuRepositoryManager
import com.rk.terminal.ui.components.SettingsDropdown
import com.rk.terminal.ui.components.SettingsLink
import com.rk.terminal.ui.components.SettingsOption
import com.rk.terminal.ui.routes.MainActivityRoutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Settings(navController: NavHostController) {
    val context = LocalContext.current
    var workingMode by remember { mutableIntStateOf(Settings.working_Mode) }
    var distribution by remember { mutableIntStateOf(Settings.terminal_distribution) }
    var inputMode by remember { mutableIntStateOf(Settings.input_mode) }
    var prootMode by remember { mutableStateOf(ProotSeccompCompatibility.getMode(context)) }

    PreferenceLayout(label = stringResource(strings.settings)) {
        item {
            PreferenceGroup(
                heading = stringResource(strings.section_terminal_general),
                dividerStartIndent = 54.dp,
            ) {
                SettingsDropdown(
                    title = stringResource(strings.default_working_mode),
                    iconRes = drawables.ic_lucide_terminal,
                    value = workingMode,
                    options = listOf(
                        SettingsOption(WorkingMode.ALPINE, "Alpine", stringResource(strings.alpine_desc)),
                        SettingsOption(WorkingMode.UBUNTU, "Ubuntu", stringResource(strings.ubuntu_desc)),
                        SettingsOption(WorkingMode.ANDROID, "Android", stringResource(strings.android_desc)),
                    ),
                ) { mode ->
                    // The Android shell does not replace the selected Linux environment.
                    if (TerminalDistribution.isLinuxWorkingMode(mode)) {
                        Settings.terminal_distribution = mode
                        distribution = mode
                    }
                    Settings.working_Mode = mode
                    workingMode = mode
                }
                SettingsDropdown(
                    title = stringResource(strings.input_mode),
                    iconRes = drawables.ic_lucide_keyboard,
                    value = inputMode,
                    options = listOf(
                        SettingsOption(
                            InputMode.DEFAULT,
                            stringResource(strings.input_mode_default),
                            stringResource(strings.input_mode_default_desc),
                        ),
                        SettingsOption(
                            InputMode.TYPE_NULL,
                            stringResource(strings.input_mode_type_null),
                            stringResource(strings.input_mode_type_null_desc),
                        ),
                        SettingsOption(
                            InputMode.VISIBLE_PASSWORD,
                            stringResource(strings.input_mode_visible_password),
                            stringResource(strings.input_mode_visible_password_desc),
                        ),
                    ),
                ) {
                    Settings.input_mode = it
                    inputMode = it
                }
                SettingsLink(
                    title = stringResource(strings.customizations),
                    iconRes = drawables.ic_lucide_sliders,
                ) {
                    navController.navigate(MainActivityRoutes.Customization) { launchSingleTop = true }
                }
            }
        }
        item {
            PreferenceGroup(
                heading = stringResource(strings.section_terminal_environment),
                dividerStartIndent = 54.dp,
            ) {
                PackageMirror(distribution)
                SettingsDropdown(
                    title = stringResource(strings.proot_mode),
                    iconRes = drawables.ic_lucide_settings,
                    value = prootMode,
                    options = listOf(
                        SettingsOption(Mode.AUTOMATIC, stringResource(strings.proot_mode_auto)),
                        SettingsOption(Mode.DEFAULT, stringResource(strings.proot_mode_default)),
                        SettingsOption(Mode.COMPATIBILITY, stringResource(strings.proot_mode_compatibility)),
                    ),
                ) {
                    ProotSeccompCompatibility.setMode(context, it)
                    prootMode = it
                }
                SettingsLink(
                    title = stringResource(strings.all_file_access),
                    description = stringResource(strings.all_file_access_desc),
                    iconRes = drawables.ic_lucide_folder,
                ) { openFileAccessSettings(context) }
            }
        }
    }
}

@Composable
private fun PackageMirror(distribution: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ubuntu = distribution == WorkingMode.UBUNTU
    var mirror by remember(distribution) {
        mutableIntStateOf(if (ubuntu) Settings.ubuntu_package_mirror else Settings.alpine_package_mirror)
    }
    var applying by remember { mutableStateOf(false) }
    SettingsDropdown(
        title = stringResource(if (ubuntu) strings.ubuntu_package_mirror else strings.alpine_package_mirror),
        iconRes = drawables.ic_lucide_package,
        value = mirror,
        enabled = !applying,
        options = if (ubuntu) {
            listOf(
                SettingsOption(
                    UbuntuPackageMirror.OFFICIAL,
                    stringResource(strings.ubuntu_package_mirror_official),
                    stringResource(strings.ubuntu_package_mirror_official_desc),
                ),
                SettingsOption(
                    UbuntuPackageMirror.TSINGHUA,
                    stringResource(strings.ubuntu_package_mirror_tsinghua),
                    stringResource(strings.ubuntu_package_mirror_tsinghua_desc),
                ),
            )
        } else {
            listOf(
                SettingsOption(
                    AlpinePackageMirror.OFFICIAL,
                    stringResource(strings.alpine_package_mirror_official),
                    stringResource(strings.alpine_package_mirror_official_desc),
                ),
                SettingsOption(
                    AlpinePackageMirror.TSINGHUA,
                    stringResource(strings.alpine_package_mirror_tsinghua),
                    stringResource(strings.alpine_package_mirror_tsinghua_desc),
                ),
            )
        },
    ) { source ->
        applying = true
        if (ubuntu) Settings.ubuntu_package_mirror = source else Settings.alpine_package_mirror = source
        mirror = source
        scope.launch {
            val message = try {
                val applied = withContext(Dispatchers.IO) {
                    if (ubuntu) UbuntuRepositoryManager.applyRepositoryToInstalledRootfs(source).applied
                    else AlpineRepositoryManager.applyRepositoryToInstalledRootfs(source).applied
                }
                context.getString(
                    when {
                        ubuntu && applied -> strings.ubuntu_package_mirror_applied
                        ubuntu -> strings.ubuntu_package_mirror_pending
                        applied -> strings.alpine_package_mirror_applied
                        else -> strings.alpine_package_mirror_pending
                    },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                context.getString(
                    if (ubuntu) strings.ubuntu_package_mirror_failed else strings.alpine_package_mirror_failed,
                    error.message ?: error.javaClass.simpleName,
                )
            } finally {
                applying = false
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}

private fun openFileAccessSettings(context: Context) {
    val packageUri = "package:${context.packageName}".toUri()
    val intents = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(Intent(SystemSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri))
            add(Intent(SystemSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
        add(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
    }
    if (intents.none { runCatching { context.startActivity(it) }.isSuccess }) {
        Toast.makeText(context, strings.terminal_settings_error, Toast.LENGTH_SHORT).show()
    }
}
