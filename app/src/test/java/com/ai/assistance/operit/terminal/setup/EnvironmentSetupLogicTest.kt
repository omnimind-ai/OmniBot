package com.ai.assistance.operit.terminal.setup

import com.rk.settings.UbuntuPackageMirror
import com.rk.terminal.runtime.UbuntuRepositoryManager
import com.rk.terminal.ui.screens.settings.WorkingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EnvironmentSetupLogicTest {
    @Test
    fun piInstallsFromTheCatalogOnBothDistributionsAndUsesItsHealthCommand() {
        for (mode in listOf(WorkingMode.ALPINE, WorkingMode.UBUNTU)) {
            val commands = EnvironmentSetupLogic.buildInstallCommands(
                selectedPackageIds = listOf("pi"), repositorySetupCommand = "", workingMode = mode,
                harnessInstallCommands = mapOf("pi" to "catalog-pi-installer"),
            )
            assertTrue(commands.contains("catalog-pi-installer"))
            assertTrue(commands.any { it.contains("bash") && it.contains("ripgrep") })
        }
        assertTrue(EnvironmentSetupLogic.buildInventoryProbeCommand(listOf("pi")).contains("omnibot-pi-acp --health"))
        assertTrue(EnvironmentSetupLogic.buildValidationCommands(listOf("pi")).any { it.contains("omnibot-pi-acp --health") })
    }

    @Test
    fun inventoryParsing_preservesEmptyVersionsAndUnknownStatus() {
        val parsed = EnvironmentSetupLogic.parseInventoryProbeOutput(
            "noise\n__OMNI_ENV__\tnpm\tMISSING\t\n" +
                "__OMNI_ENV__\tgit\tREADY\t\r\n" +
                "__OMNI_ENV__\tpython\tERROR\t\n" +
                "__OMNI_ENV__\tuv\tINVALID\tno\n" +
                "__OMNI_ENV__\tpip\tMISSING"
        )
        assertEquals(false, parsed.getValue("npm").ready)
        assertEquals(true, parsed.getValue("git").ready)
        assertEquals(null, parsed.getValue("git").version)
        assertEquals(null, parsed.getValue("python").ready)
        assertEquals(false, parsed.getValue("pip").ready)
        assertTrue(!parsed.containsKey("uv"))
    }

    @Test
    fun inventoryProbe_checksExitStatusAndContinuesAfterComponentFailure() {
        // The host macOS has no /root; emulate only the core cwd check.
        val command = "cd() { :; }; git() { echo broken-binary; return 7; }; ssh() { echo OpenSSH-test; };\n" +
            EnvironmentSetupLogic.buildInventoryProbeCommand(listOf("git", "ssh_client"))
        val shell = if (File("/bin/dash").canExecute()) "/bin/dash" else "/bin/sh"
        val process = ProcessBuilder(shell, "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.waitFor())
        val parsed = EnvironmentSetupLogic.parseInventoryProbeOutput(output)
        assertEquals(null, parsed.getValue("git").ready)
        assertEquals(null, parsed.getValue("git").version)
        assertEquals(true, parsed.getValue("ssh_client").ready)
        assertEquals("OpenSSH-test", parsed.getValue("ssh_client").version)
    }

    @Test
    fun inventoryProbe_isolatesBadSubstitutionAndAcceptsEmptySuccessfulVersion() {
        val command = "cd() { :; }; git() { eval 'echo ${'$'}{broken!}'; }; ssh() { :; };\n" +
            EnvironmentSetupLogic.buildInventoryProbeCommand(listOf("git", "ssh_client"))
        val shell = if (File("/bin/dash").canExecute()) "/bin/dash" else "/bin/sh"
        val process = ProcessBuilder(shell, "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.waitFor())
        val parsed = EnvironmentSetupLogic.parseInventoryProbeOutput(output)
        assertEquals(null, parsed.getValue("git").ready)
        assertEquals(true, parsed.getValue("ssh_client").ready)
        assertEquals(null, parsed.getValue("ssh_client").version)
    }

    @Test
    fun inventoryProbe_coreFailureRemainsFatal() {
        val process = ProcessBuilder("/bin/sh", "-c", "cd() { return 1; };\n" +
            EnvironmentSetupLogic.buildInventoryProbeCommand(listOf("git")))
            .redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertTrue(output, process.waitFor() != 0)
        assertTrue(EnvironmentSetupLogic.parseInventoryProbeOutput(output).isEmpty())
    }

    @Test
    fun buildInstallCommands_usesAlpinePackagesAndUvBootstrap() {
        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = listOf("python", "pip", "uv", "nodejs", "ssh_client"),
            repositorySetupCommand = ""
        )

        val apkAdd = commands.first { it.contains("omnibot_apk_add") }
        assertTrue(apkAdd.contains("python3"))
        assertTrue(apkAdd.contains("py3-pip"))
        assertTrue(apkAdd.contains("nodejs"))
        assertTrue(apkAdd.contains("npm"))
        assertTrue(apkAdd.contains("openssh-client-default"))

        assertTrue(commands.contains("ln -sf /usr/bin/python3 /usr/local/bin/python || true"))
        assertTrue(commands.contains("ln -sf /usr/bin/pip3 /usr/local/bin/pip || true"))
        assertTrue(
            commands.contains(
                "if ! apk add --no-cache uv; then python3 -m pip install --break-system-packages --upgrade uv; fi"
            )
        )
    }

    @Test
    fun buildInstallCommands_prependsRepositorySetupWhenProvided() {
        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = listOf("curl"),
            repositorySetupCommand = "echo mirror-ready"
        )

        assertEquals("echo mirror-ready", commands.first())
        assertTrue(commands.any { it.contains("omnibot_apk_add 'curl'") })
    }

    @Test
    fun buildInstallCommands_usesUbuntuPackagesAndApt() {
        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = listOf("python", "pip", "uv", "nodejs", "ssh_client", "xz"),
            repositorySetupCommand = UbuntuRepositoryManager.buildRepositorySetupCommand(
                UbuntuPackageMirror.TSINGHUA
            ),
            workingMode = WorkingMode.UBUNTU
        )

        val ubuntuRepositorySetup = commands.first()
        assertTrue(ubuntuRepositorySetup.contains("mirrors.tuna.tsinghua.edu.cn/ubuntu-ports"))
        assertTrue(ubuntuRepositorySetup.contains("ubuntu-repositories"))

        val nodeRepositorySetup = commands.first { it.contains("deb.nodesource.com/node_22.x") }
        assertTrue(nodeRepositorySetup.contains("nodesource-repo.gpg.key"))
        assertTrue(nodeRepositorySetup.contains("Architectures: %s"))

        val aptInstall = commands.last { it.startsWith("apt-get update") }
        assertTrue(aptInstall.contains("python3"))
        assertTrue(aptInstall.contains("python3-pip"))
        assertTrue(aptInstall.contains("nodejs"))
        assertTrue(!aptInstall.split(Regex("\\s+")).contains("npm"))
        assertTrue(aptInstall.contains("openssh-client"))
        assertTrue(aptInstall.contains("xz-utils"))
        assertTrue(commands.contains("python3 -m pip install --break-system-packages --upgrade uv"))
    }

    @Test
    fun buildInstallCommands_codexInstallsOfficialCliAndRuntimeDependencies() {
        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = listOf("codex"),
            repositorySetupCommand = ""
        )

        val apkAdd = commands.first { it.contains("omnibot_apk_add") }
        assertTrue(apkAdd.contains("nodejs"))
        assertTrue(apkAdd.contains("npm"))
        assertTrue(apkAdd.contains("git"))
        assertTrue(commands.contains("npm config set prefix /root/.npm-global"))
        assertTrue(
            commands.contains(
                "npm install -g --no-audit --no-fund @openai/codex@latest"
            )
        )
        assertTrue(
            commands.contains(
                "ln -sf /root/.npm-global/bin/codex /usr/local/bin/codex || true"
            )
        )
    }

    @Test
    fun buildInventoryProbeCommand_codexChecksCliFromManagedNpmPath() {
        val command = EnvironmentSetupLogic.buildInventoryProbeCommand(listOf("codex"))

        assertTrue(command.contains("/root/.npm-global/bin"))
        assertTrue(command.contains("command -v codex"))
        assertTrue(command.contains("codex --version"))
    }

    @Test
    fun buildInstallCommands_installsClaudeCodeAndOpenCodeInManagedNpmPath() {
        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = listOf("claude_code", "opencode"),
            repositorySetupCommand = "",
            harnessInstallCommands = mapOf("opencode" to "catalog-opencode-installer")
        )

        val apkAdd = commands.first { it.contains("omnibot_apk_add") }
        assertTrue(apkAdd.contains("nodejs"))
        assertTrue(apkAdd.contains("npm"))
        assertTrue(commands.count { it == "npm config set prefix /root/.npm-global" } == 1)
        assertTrue(
            commands.contains(
                "npm install -g --no-audit --no-fund @agentclientprotocol/claude-agent-acp@latest"
            )
        )
        assertTrue(
            commands.contains(
                "ln -sf /root/.npm-global/bin/claude-agent-acp /usr/local/bin/claude-agent-acp || true"
            )
        )
        assertTrue(commands.contains("catalog-opencode-installer"))
        assertTrue(
            commands.contains(
                "ln -sf /root/.npm-global/bin/opencode /usr/local/bin/opencode || true"
            )
        )
    }

    @Test
    fun buildInventoryProbeCommand_detectsClaudeCodeAndOpenCode() {
        val command = EnvironmentSetupLogic.buildInventoryProbeCommand(
            listOf("claude_code", "opencode")
        )

        assertTrue(command.contains("/root/.npm-global/bin"))
        assertTrue(command.contains("command -v claude-agent-acp"))
        assertTrue(!command.contains("claude-agent-acp --version"))
        assertTrue(command.contains("command -v opencode"))
        assertTrue(command.contains("opencode --version"))
    }

    @Test
    fun buildInstallCommands_installsOfficialKimiCodeRuntime() {
        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = listOf("kimi"),
            repositorySetupCommand = "",
        )

        val apkAdd = commands.first { it.contains("omnibot_apk_add") }
        assertTrue(apkAdd.contains("nodejs"))
        assertTrue(apkAdd.contains("npm"))
        assertTrue(apkAdd.contains("git"))
        val npmInstall = commands.first { it.contains("@moonshot-ai/kimi-code@latest") }
        assertTrue(npmInstall.contains("--no-audit"))
        assertTrue(npmInstall.contains("registry.npmmirror.com"))
        assertTrue(
            commands.contains(
                "ln -sf /root/.npm-global/bin/kimi /usr/local/bin/kimi || true",
            ),
        )
    }

    @Test
    fun buildInventoryProbeCommand_requiresKimiCodeNodeVersion() {
        val command = EnvironmentSetupLogic.buildInventoryProbeCommand(listOf("kimi"))

        assertTrue(command.contains("command -v kimi"))
        assertTrue(command.contains("major === 22 && minor < 19"))
        assertTrue(command.contains("kimi --version"))
    }

    @Test
    fun buildAlpinePackageInstallCommand_repairsAndRetriesOneInterruptedTransaction() {
        val tempDir = Files.createTempDirectory("omnibot-apk-retry-test").toFile()
        try {
            val invocationLog = File(tempDir, "apk-invocations.log")
            val fakeApk = File(tempDir, "apk").apply {
                writeText(
                    """
                        #!/bin/sh
                        printf '%s\n' "${'$'}*" >> "${'$'}OMNIBOT_TEST_APK_LOG"
                        if [ "${'$'}1" = "fix" ]; then
                          if [ "${'$'}3" = "--upgrade" ]; then
                            exit 0
                          fi
                          exit 1
                        fi
                        add_attempts="${'$'}(grep -c '^add ' "${'$'}OMNIBOT_TEST_APK_LOG" 2>/dev/null || true)"
                        if [ "${'$'}add_attempts" -eq 1 ]; then
                          exit 5
                        fi
                        exit 0
                    """.trimIndent()
                )
                setExecutable(true)
            }
            assertTrue(fakeApk.canExecute())

            val command = buildAlpinePackageInstallCommand(
                listOf("build-base", "python3")
            )
            val process = ProcessBuilder("/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .apply {
                    environment()["OMNIBOT_TEST_APK_LOG"] = invocationLog.absolutePath
                    environment()["PATH"] =
                        tempDir.absolutePath + File.pathSeparator + environment()["PATH"]
                }
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()

            assertEquals(output, 0, exitCode)
            assertEquals(
                listOf(
                    "add --no-cache build-base python3",
                    "fix --no-cache",
                    "fix --no-cache --upgrade",
                    "add --no-cache build-base python3"
                ),
                invocationLog.readLines()
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun buildAlpinePackageInstallCommand_fallsBackToAliyunWhenSelectedMirrorReturnsForbidden() {
        val tempDir = Files.createTempDirectory("omnibot-apk-mirror-fallback").toFile()
        try {
            val etcApk = File(tempDir, "etc/apk").apply { mkdirs() }
            val releaseFile = File(tempDir, "etc/alpine-release").apply { writeText("3.21.0\n") }
            val reposFile = File(etcApk, "repositories").apply {
                writeText("https://mirrors.tuna.tsinghua.edu.cn/alpine/v3.21/main\n")
            }
            val fakeApk = File(tempDir, "apk").apply {
                writeText(
                    """
                        #!/bin/sh
                        current_repo="${'$'}(head -n 1 "${reposFile.absolutePath}")"
                        case "${'$'}current_repo" in
                          *mirrors.aliyun.com*) exit 0 ;;
                          *) exit 4 ;;
                        esac
                    """.trimIndent()
                )
                setExecutable(true)
            }
            assertTrue(fakeApk.canExecute())

            val command = buildAlpinePackageInstallCommand(listOf("nodejs", "npm"))
                .replace("/etc/alpine-release", releaseFile.absolutePath)
                .replace("/etc/apk", etcApk.absolutePath)
            val process = ProcessBuilder("/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .apply {
                    environment()["PATH"] =
                        tempDir.absolutePath + File.pathSeparator + environment()["PATH"]
                }
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()

            assertEquals(output, 0, exitCode)
            assertTrue(reposFile.readText().contains("https://mirrors.aliyun.com/alpine/v3.21/main"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun buildInventoryProbeCommand_validatesRuntimeCwdForNodeAndPython() {
        val command = EnvironmentSetupLogic.buildInventoryProbeCommand(listOf("nodejs", "python", "pip"))

        assertTrue(command.contains("node -e 'process.cwd();"))
        assertTrue(command.contains("process.versions.node"))
        assertTrue(command.contains("python3 -c 'import os; os.getcwd()'"))
        assertTrue(command.contains("pip3 --version"))
    }

    @Test
    fun buildSetupScript_validatesSelectedPackagesBeforeSuccess() {
        val commands = EnvironmentSetupLogic.buildInstallCommands(
            selectedPackageIds = listOf("nodejs", "python", "pip"),
            repositorySetupCommand = ""
        )
        val script = EnvironmentSetupLogic.buildSetupScript(
            commands = commands,
            selectedPackageIds = listOf("nodejs", "python", "pip")
        )

        assertTrue(script.contains("run_validate()"))
        assertTrue(script.contains("校验基础目录操作"))
        assertTrue(script.contains("node -e 'process.cwd();"))
        assertTrue(script.contains("python3 -c 'import os; os.getcwd()'"))
        assertTrue(script.contains("pip3 --version"))
        assertTrue(script.contains("/bin/sh -e -c"))
        assertTrue(script.indexOf("run_setup && run_validate") < script.indexOf("选中的环境已准备完成"))
    }

    @Test
    fun buildValidationCommands_wrapsChecksForAndJoinedExecution() {
        val commands = EnvironmentSetupLogic.buildValidationCommands(listOf("nodejs"))

        assertTrue(commands.isNotEmpty())
        assertTrue(commands.all { it.startsWith("{ ") && it.endsWith("; }") })
        assertTrue(commands.any { it.contains("exit 1") })
    }

    @Test
    fun buildSetupScript_isShellSafeForEveryPackageCombination() {
        val packageIds = EnvironmentSetupLogic.packageDefinitions.map { it.id }
        val workingModes = listOf(WorkingMode.ALPINE, WorkingMode.UBUNTU)
        val processes = workingModes.associateWith { workingMode ->
            ProcessBuilder("/bin/sh", "-n")
                .redirectErrorStream(true)
                .start()
        }
        val writers = processes.mapValues { (_, process) ->
            process.outputStream.bufferedWriter()
        }

        try {
            val total = 1 shl packageIds.size
            for (mask in 1 until total) {
                val selectedPackageIds = packageIds.filterIndexed { index, _ ->
                    mask and (1 shl index) != 0
                }
                workingModes.forEach { workingMode ->
                    val repositorySetupCommand = if (workingMode == WorkingMode.UBUNTU) {
                        UbuntuRepositoryManager.buildRepositorySetupCommand(
                            UbuntuPackageMirror.TSINGHUA
                        )
                    } else {
                        ""
                    }
                    val distroCommands = EnvironmentSetupLogic.buildInstallCommands(
                        selectedPackageIds = selectedPackageIds,
                        repositorySetupCommand = repositorySetupCommand,
                        workingMode = workingMode,
                        harnessInstallCommands = mapOf(
                            "opencode" to File("src/main/assets/acp/install/opencode.sh").readText(),
                            "pi" to File("src/main/assets/acp/install/pi.sh").readText(),
                            "antigravity" to File("src/main/assets/acp/install/antigravity.sh").readText(),
                        ),
                    )
                    val script = EnvironmentSetupLogic.buildSetupScript(
                        commands = distroCommands,
                        selectedPackageIds = selectedPackageIds,
                        workingMode = workingMode
                    )
                    val writer = writers.getValue(workingMode)
                    writer.write("# combination mask=$mask\n")
                    writer.write(script)
                    writer.write("\n")
                }
            }
        } finally {
            writers.values.forEach { writer ->
                runCatching { writer.close() }
            }
        }

        processes.forEach { (workingMode, process) ->
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            val exitCode = process.waitFor()

            assertEquals(
                "Shell syntax check failed for mode=$workingMode: $output",
                0,
                exitCode
            )
        }
    }
}
