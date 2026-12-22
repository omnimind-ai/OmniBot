package cn.com.omnimind.bot.terminal

import android.content.Context
import android.content.Intent
import com.ai.assistance.operit.terminal.setup.EnvironmentSetupLogic
import com.ai.assistance.operit.terminal.utils.SourceManager
import com.rk.terminal.runtime.SETUP_SCRIPT_NAME
import com.rk.settings.Settings
import com.rk.terminal.ui.activities.terminal.MainActivity
import java.io.File

object EmbeddedTerminalLaunchHelper {
    fun launch(
        context: Context,
        openSetup: Boolean = false,
        setupPackageIds: List<String> = emptyList()
    ) {
        val setup = openSetup && prepareSetup(context, setupPackageIds)
        // The host entry point is the Linux environment. The terminal's own default shell may
        // have been switched to Android, which has no package script to offer.
        val mode = Settings.terminal_distribution
        context.startActivity(
            MainActivity.launchIntent(context, mode, setup)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    private fun prepareSetup(context: Context, packageIds: List<String>): Boolean {
        val selected = packageIds.map(String::trim).filter(String::isNotEmpty).distinct()
        if (selected.isEmpty()) return false

        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = selected,
            sourceManager = SourceManager(context),
            context = context,
        )
        if (commands.isEmpty()) return false

        val script = File(context.filesDir.parentFile, "local/bin/$SETUP_SCRIPT_NAME")
        script.parentFile?.mkdirs()
        script.writeText(
            EnvironmentSetupLogic.buildSetupScript(
                commands = commands,
                selectedPackageIds = selected,
                workingMode = Settings.terminal_distribution,
            )
        )
        return true
    }
}
