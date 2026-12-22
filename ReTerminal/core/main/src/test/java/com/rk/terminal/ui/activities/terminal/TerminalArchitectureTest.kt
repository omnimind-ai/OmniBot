package com.rk.terminal.ui.activities.terminal

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ProviderInfo
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.KeyEvent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.graphics.ColorUtils
import com.rk.AlpineDocumentProvider
import com.rk.libcommons.terminalHomeDir
import com.rk.settings.Settings
import com.rk.settings.ShortcutBinding
import com.rk.settings.WorkingMode
import com.rk.terminal.runtime.OMNIBOT_SETUP_SESSION_ID
import com.rk.terminal.runtime.EmbeddedRuntimeInstaller
import com.rk.terminal.runtime.TerminalCommand
import com.rk.terminal.runtime.TerminalDistribution
import com.rk.terminal.runtime.TerminalProcessEnvironment
import com.rk.terminal.runtime.TerminalSessionFactory
import com.rk.terminal.service.HeadlessTerminalSessionClient
import com.rk.terminal.service.SessionKind
import com.rk.terminal.service.SessionService
import com.rk.terminal.ui.activities.terminal.TerminalActivityViewModel.TerminalInstallController
import com.rk.terminal.ui.activities.terminal.TerminalActivityViewModel.TerminalInstallController.InstallUiState
import com.rk.terminal.ui.screens.terminal.TerminalAppearance
import com.rk.terminal.ui.screens.terminal.TerminalBackEnd
import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TextStyle
import com.termux.view.TerminalView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.`when`
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.nio.file.Files

/** Terminal contracts that do not need a composed screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32], application = Application::class)
class TerminalArchitectureTest {
    private val application: Application get() = RuntimeEnvironment.getApplication()
    private var previousApplication: Application? = null

    @Before
    fun initialize() {
        previousApplication = com.rk.libcommons.application
        com.rk.libcommons.application = application
    }

    @After
    fun restore() {
        com.rk.libcommons.application = previousApplication
    }

    @Test
    fun homeComesFromTheShellKindAlone() {
        assertEquals("/root", TerminalProcessEnvironment.build(application, "shell", TerminalDistribution.alpine)["HOME"])
        assertEquals("/root", TerminalProcessEnvironment.build(application, "shell", TerminalDistribution.ubuntu)["HOME"])
        assertEquals("/sdcard", TerminalProcessEnvironment.build(application, "shell", null)["HOME"])
    }

    @Test
    fun sessionsInheritHomeAndNoLongerReceiveTheLegacyVariables() {
        fun environment(workingMode: Int): List<String> {
            val session = TerminalSessionFactory.createSession(
                application, HeadlessTerminalSessionClient, "main", workingMode = workingMode,
            )
            // The environment is what the PTY receives; the session keeps it private.
            val environment = TerminalSession::class.java.getDeclaredField("mEnv").apply { isAccessible = true }
            return (environment.get(session) as Array<*>).map { it as String }
        }
        val android = environment(WorkingMode.ANDROID)
        val alpine = environment(WorkingMode.ALPINE)
        assertEquals(listOf("HOME=/sdcard"), android.filter { it.startsWith("HOME=") })
        assertEquals(listOf("HOME=/root"), alpine.filter { it.startsWith("HOME=") })
        for (line in android + alpine) {
            assertFalse(line, line.startsWith("DEBUG=") || line.startsWith("RISH_APPLICATION_ID="))
        }
    }

    @Test
    fun anUnboundShortcutHasNoDisplayText() {
        assertEquals("", ShortcutBinding().toDisplayString())
        assertTrue(ShortcutBinding(ctrl = true, shift = true, keyCode = KeyEvent.KEYCODE_V).toDisplayString().isNotEmpty())
    }

    @Test
    fun theTerminalActivityIsSingleTopAndTheHomeProviderIsDisabled() {
        val manifest = XmlPullParserFactory.newInstance().newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(mergedManifest().inputStream(), null)
        }
        val android = "http://schemas.android.com/apk/res/android"
        var launchMode: String? = null
        var providerEnabled: String? = null
        while (manifest.next() != XmlPullParser.END_DOCUMENT) {
            if (manifest.eventType != XmlPullParser.START_TAG) continue
            when (manifest.getAttributeValue(android, "name")) {
                MainActivity::class.java.name -> launchMode = manifest.getAttributeValue(android, "launchMode")
                AlpineDocumentProvider::class.java.name -> providerEnabled = manifest.getAttributeValue(android, "enabled")
            }
        }
        assertEquals("singleTop", launchMode)
        assertEquals("false", providerEnabled)
    }

    // The build plugin hands the unit tests the manifest it merged for them.
    private fun mergedManifest(): File {
        val config = java.util.Properties()
        requireNotNull(javaClass.classLoader?.getResourceAsStream("com/android/tools/test_config.properties"))
            .use(config::load)
        val location = requireNotNull(config.getProperty("android_merged_manifest"))
        return generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .map { it.resolve(location) }
            .firstOrNull(File::isFile) ?: error("The merged test manifest $location is missing.")
    }

    @Test
    fun documentIdsResolveOnlyOntoRealPathsInsideTheHomeDirectory() {
        val temporary = Files.createTempDirectory("terminal-home").toFile()
        try {
            val home = File(temporary, "root").canonicalFile.apply { mkdirs() }
            val sibling = File(temporary, "root2").canonicalFile.apply { mkdirs() }
            val notes = File(home, "notes.txt").apply { writeText("hello") }
            assertEquals(notes, AlpineDocumentProvider.resolveContained(home, notes.path))
            assertEquals(home, AlpineDocumentProvider.resolveContained(home, File(home, "../root").path))
            // A sibling that merely shares the prefix is outside.
            assertThrows(SecurityException::class.java) {
                AlpineDocumentProvider.resolveContained(home, File(sibling, "notes.txt").path)
            }
            assertThrows(SecurityException::class.java) {
                AlpineDocumentProvider.resolveContained(home, File(home, "../root2/notes.txt").path)
            }
            assertThrows(SecurityException::class.java) {
                AlpineDocumentProvider.resolveContained(home, temporary.canonicalPath)
            }
            assertTrue(AlpineDocumentProvider.isInside(home, home))
            assertTrue(AlpineDocumentProvider.isInside(home, notes))
            assertFalse(AlpineDocumentProvider.isInside(home, File(temporary, "root2")))
            assertFalse(AlpineDocumentProvider.isInside(File(home, "ro"), home))
        } finally {
            temporary.deleteRecursively()
        }
    }

    @Test
    fun theProviderRefusesTraversalSiblingPrefixesSymlinksAndEscapingNames() {
        val home = terminalHomeDir(WorkingMode.ALPINE)
        val sibling = File(home.parentFile, "root2").apply { mkdirs() }
        val secret = File(sibling, "secret.txt").apply { writeText("private key") }
        val notes = File(home, "notes.txt").apply { writeText("hello") }
        val link = File(home, "escape")
        Files.deleteIfExists(link.toPath())
        Files.createSymbolicLink(link.toPath(), secret.toPath())
        // The values the merged manifest declares for the provider.
        val provider = Robolectric.buildContentProvider(AlpineDocumentProvider::class.java)
            .create(
                ProviderInfo().apply {
                    authority = "${application.packageName}.documents"
                    exported = true
                    grantUriPermissions = true
                    readPermission = "android.permission.MANAGE_DOCUMENTS"
                    writePermission = "android.permission.MANAGE_DOCUMENTS"
                }
            ).get()

        val roots = provider.queryRoots(null)
        assertTrue(roots.moveToFirst())
        val rootId = roots.getString(roots.getColumnIndexOrThrow(DocumentsContract.Root.COLUMN_ROOT_ID))
        assertEquals(home.canonicalPath, rootId)
        assertTrue(provider.queryDocument(notes.path, null).moveToFirst())
        assertTrue(provider.isChildDocument(rootId, notes.path))
        assertTrue(provider.isChildDocument(rootId, rootId))

        for (outside in listOf(secret.path, File(home, "../root2/secret.txt").path, link.path)) {
            assertThrows(SecurityException::class.java) { provider.queryDocument(outside, null) }
            assertThrows(SecurityException::class.java) { provider.openDocument(outside, "r", null) }
            assertFalse(outside, provider.isChildDocument(rootId, outside))
        }
        for (name in listOf("..", "../escape.txt", "sub/escape.txt")) {
            assertThrows(SecurityException::class.java) { provider.createDocument(rootId, "text/plain", name) }
        }
        assertFalse(File(sibling, "escape.txt").exists())
        assertFalse(File(home, "sub").exists())
        assertEquals(File(home, "new.txt").canonicalPath, provider.createDocument(rootId, "text/plain", "new.txt"))

        // Search never leaves the home directory, not through a link and not through a name match.
        assertEquals(1, provider.querySearchDocuments(rootId, "notes", null).count)
        assertEquals(0, provider.querySearchDocuments(rootId, "secret", null).count)
    }
}

/** Interactive shells and background agent PTYs share one service but never one selection. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TerminalSessionIsolationTest {
    private val application: Application get() = RuntimeEnvironment.getApplication()
    private var previousApplication: Application? = null
    private lateinit var controller: ServiceController<SessionService>
    private lateinit var binder: SessionService.SessionBinder

    @Before
    fun start() {
        previousApplication = com.rk.libcommons.application
        com.rk.libcommons.application = application
        controller = Robolectric.buildService(SessionService::class.java).create()
        binder = controller.get().onBind(null) as SessionService.SessionBinder
    }

    @After
    fun stop() {
        controller.destroy()
        com.rk.libcommons.application = previousApplication
    }

    // The native PTY is unavailable in a JVM test. A headless session creates its emulator
    // immediately, so its TerminalSession is replaced by a constructed mock.
    private fun headless(id: String): TerminalSession = mockConstruction(TerminalSession::class.java).use {
        val access = binder.createHeadlessSession(id, application, WorkingMode.ANDROID)
        assertTrue(access.created)
        access.session
    }

    @Test
    fun aHeadlessSessionIsRegisteredWithoutBecomingTheSelectedSession() {
        val agent = headless("agent_task")
        assertEquals(setOf("agent_task"), binder.sessionState.value.sessions.keys)
        assertNull(binder.sessionState.value.selectedId)
        assertTrue(binder.sessionState.value.interactiveSessions.isEmpty())
        binder.selectSession("agent_task")
        assertNull(binder.sessionState.value.selectedId)
        assertSame(agent, binder.getSession("agent_task"))
    }

    @Test
    fun aShellOpenedBesideAnAgentSessionIsTheOnlyOneOfferedToTheScreen() {
        val agent = headless("agent_task")
        val shell = binder.createSession("main-android", application, WorkingMode.ANDROID)
        assertEquals("main-android", binder.sessionState.value.selectedId)
        assertEquals(setOf("main-android"), binder.sessionState.value.interactiveSessions.keys)
        assertSame(agent, binder.getSession("agent_task"))
        assertSame(shell, binder.getSession("main-android"))
    }

    @Test
    fun closingTheLastShellLeavesNoSelectionWhileTheAgentKeepsRunning() {
        val agent = headless("agent_task")
        binder.createSession("one", application, WorkingMode.ANDROID)
        binder.createSession("two", application, WorkingMode.ANDROID)
        assertEquals("two", binder.sessionState.value.selectedId)
        binder.terminateSession("two")
        assertEquals("one", binder.sessionState.value.selectedId)
        binder.terminateSession("one")
        assertEquals(setOf("agent_task"), binder.sessionState.value.sessions.keys)
        assertNull(binder.sessionState.value.selectedId)
        assertSame(agent, binder.getSession("agent_task"))
        assertSame(binder, SessionService.runningBinder())
    }

    @Test
    fun closingAShellSelectsAnotherShellNeverTheAgentPty() {
        binder.createSession("one", application, WorkingMode.ANDROID)
        val agent = headless("agent_task")
        binder.createSession("two", application, WorkingMode.ANDROID)
        binder.createSession("three", application, WorkingMode.ANDROID)
        binder.selectSession("two")
        binder.terminateSession("two")
        assertEquals("three", binder.sessionState.value.selectedId)
        binder.terminateSession("three")
        assertEquals("one", binder.sessionState.value.selectedId)
        assertSame(agent, binder.getSession("agent_task"))
    }

    @Test
    fun anAgentThatTookAShellIdIsNeitherShownNorReplaced() {
        val agent = headless("main-android")
        binder.selectSession("main-android")
        assertNull(binder.sessionState.value.selectedId)
        val shell = binder.createSession("main-android", application, WorkingMode.ANDROID)
        assertEquals(setOf("main-android", "main-android-2"), binder.sessionState.value.sessions.keys)
        assertSame(agent, binder.getSession("main-android"))
        assertSame(shell, binder.getSession("main-android-2"))
        assertEquals("main-android-2", binder.sessionState.value.selectedId)
    }

    @Test
    fun theNotificationExitActionEndsTheAgentSessionToo() {
        headless("agent_task")
        val exit = Intent(application, SessionService::class.java).setAction("ACTION_EXIT")
        controller.get().onStartCommand(exit, 0, 1)
        assertTrue(binder.sessionState.value.sessions.isEmpty())
        assertNull(binder.getSession("agent_task"))
        assertNull(SessionService.runningBinder())
    }
}

/** Relaunch, recreation and background agents as seen by the terminal screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [32], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
class TerminalActivityLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val application: Application get() = RuntimeEnvironment.getApplication()
    private var previousApplication: Application? = null
    private var previousDefaultShell = WorkingMode.ALPINE
    private var controller: ActivityController<MainActivity>? = null
    private lateinit var binder: SessionService.SessionBinder
    private val created = mutableListOf<CreatedShell>()

    private class CreatedShell(val id: String, val context: Context, val request: TerminalCommand?)
    private lateinit var state: MutableStateFlow<SessionService.SessionState>

    @Before
    fun bindSessions() {
        previousApplication = com.rk.libcommons.application
        com.rk.libcommons.application = application
        previousDefaultShell = Settings.working_Mode
        state = MutableStateFlow(
            SessionService.SessionState(
                mapOf(
                    "main-android" to shell(WorkingMode.ANDROID),
                    "main1" to shell(WorkingMode.ALPINE),
                ),
                "main-android",
            )
        )
        binder = mock(SessionService.SessionBinder::class.java) { invocation ->
            // Like the service, a created shell is registered and selected. The screen hands itself
            // over as the context, which no Kotlin-safe matcher could stand in for.
            if (invocation.method.name != "createSession") return@mock RETURNS_DEFAULTS.answer(invocation)
            val id: String = invocation.getArgument(0)
            val workingMode: Int = invocation.getArgument(2)
            val session = shell(workingMode)
            created += CreatedShell(id, invocation.getArgument(1), invocation.getArgument(3))
            state.value = state.value.copy(sessions = state.value.sessions + (id to session), selectedId = id)
            session.terminal
        }
        `when`(binder.sessionState).thenReturn(state)
        `when`(binder.getSession(anyString())).thenAnswer { state.value.sessions[it.getArgument<String>(0)]?.terminal }
        doAnswer {
            state.value = state.value.copy(selectedId = it.getArgument<String>(0))
            Unit
        }.`when`(binder).selectSession(anyString())
        shadowOf(application).setComponentNameAndServiceForBindService(
            ComponentName(application, SessionService::class.java), binder
        )
    }

    @After
    fun close() {
        closeWithoutComposing()
        Settings.working_Mode = previousDefaultShell
        com.rk.libcommons.application = previousApplication
    }

    // The native PTY is unavailable in a JVM test. Keep the real emulator the view attaches to.
    private fun shell(mode: Int, kind: SessionKind = SessionKind.INTERACTIVE): SessionService.Session {
        val session = mock(TerminalSession::class.java)
        // Built before stubbing: the emulator calls back into its session while initialising.
        val emulator = TerminalEmulator(session, 40, 24, 10, 20, 100, HeadlessTerminalSessionClient)
        `when`(session.emulator).thenReturn(emulator)
        `when`(session.isRunning).thenReturn(true)
        return SessionService.Session(session, mode, kind = kind)
    }

    private fun open(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = activity
        compose.waitForIdle()
        return activity.get()
    }

    /** Leaves without composing, so a pending Linux request never reaches the installer. */
    private fun closeWithoutComposing() {
        controller?.pause()?.stop()?.destroy()
        controller = null
    }

    private fun newIntent(intent: Intent) {
        controller!!.newIntent(intent)
    }

    @Test
    fun aRequestForAnOpenShellShowsItInsteadOfOpeningAnother() {
        val activity = open()
        compose.runOnIdle { state.value = state.value.copy(selectedId = "main1") }
        newIntent(MainActivity.launchIntent(application, WorkingMode.ANDROID, setup = false))
        compose.waitForIdle()
        compose.runOnIdle {
            assertNull(activity.pendingOpen)
            assertEquals("main-android", state.value.selectedId)
        }
        assertTrue(created.isEmpty())
    }

    @Test
    fun aRequestForAClosedShellIsPrepared() {
        state.value = SessionService.SessionState(mapOf("main1" to shell(WorkingMode.ALPINE)), "main1")
        val activity = open()
        newIntent(MainActivity.launchIntent(application, WorkingMode.ANDROID, setup = false))
        assertEquals("main-android", activity.pendingOpen?.id)
        compose.waitForIdle()
        compose.runOnIdle { assertNull(activity.pendingOpen) }
        assertShellCreated(activity)
    }

    @Test
    fun aSetupRequestReplacesWhateverIsPending() {
        val activity = open()
        activity.requestSession(WorkingMode.ANDROID)
        assertTrue(activity.pendingOpen?.newSession == true)
        newIntent(MainActivity.launchIntent(application, WorkingMode.UBUNTU, setup = true))
        val pending = requireNotNull(activity.pendingOpen)
        assertEquals(OMNIBOT_SETUP_SESSION_ID, pending.id)
        assertEquals(WorkingMode.UBUNTU, pending.workingMode)
        assertTrue(pending.setup)
        assertFalse(pending.newSession)
    }

    @Test
    fun aPendingRequestIsNotReplacedByARequestForAShell() {
        val activity = open()
        activity.requestSession(WorkingMode.ANDROID)
        val pending = activity.pendingOpen
        newIntent(MainActivity.launchIntent(application, WorkingMode.ANDROID, setup = false))
        assertSame(pending, activity.pendingOpen)
    }

    @Test
    fun aNotificationIntentNeitherRequestsNorSelectsASession() {
        val activity = open()
        activity.requestSession(WorkingMode.ANDROID)
        val pending = activity.pendingOpen
        val notification = Intent(application, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        newIntent(notification)
        assertSame(pending, activity.pendingOpen)
        verify(binder, never()).selectSession(anyString())
    }

    @Test
    fun aPendingRequestSurvivesRecreationInsteadOfReplayingTheLaunchIntent() {
        val first = Robolectric.buildActivity(MainActivity::class.java).create()
        first.get().requestSession(WorkingMode.ANDROID)
        val saved = Bundle()
        first.saveInstanceState(saved)
        first.destroy()

        val relaunch = MainActivity.launchIntent(application, WorkingMode.UBUNTU, setup = false)
        val second = Robolectric.buildActivity(MainActivity::class.java, relaunch).create(saved)
        try {
            val restored = requireNotNull(second.get().pendingOpen)
            assertEquals(WorkingMode.ANDROID, restored.workingMode)
            assertTrue(restored.newSession)
            assertFalse(restored.setup)
        } finally {
            second.destroy()
        }
    }

    @Test
    fun aPendingSetupSurvivesRecreation() {
        val setup = MainActivity.launchIntent(application, WorkingMode.UBUNTU, setup = true)
        val first = Robolectric.buildActivity(MainActivity::class.java, setup).create()
        val saved = Bundle()
        first.saveInstanceState(saved)
        first.destroy()

        val shell = MainActivity.launchIntent(application, WorkingMode.ANDROID, setup = false)
        val second = Robolectric.buildActivity(MainActivity::class.java, shell).create(saved)
        try {
            val restored = requireNotNull(second.get().pendingOpen)
            assertEquals(OMNIBOT_SETUP_SESSION_ID, restored.id)
            assertTrue(restored.setup)
        } finally {
            second.destroy()
        }
    }

    @Test
    fun anAgentSessionAloneLeadsToAFreshShellInsteadOfBeingShown() {
        Settings.working_Mode = WorkingMode.ANDROID
        val agent = shell(WorkingMode.ALPINE, SessionKind.HEADLESS)
        state.value = SessionService.SessionState(mapOf("agent_task" to agent), "agent_task")
        val activity = open()
        compose.waitForIdle()
        assertShellCreated(activity)
        compose.runOnIdle {
            assertFalse(activity.isFinishing)
            assertEquals("main-android", state.value.selectedId)
            assertSame(agent.terminal, state.value.sessions["agent_task"]?.terminal)
        }
    }

    /** One Android shell was requested from the screen itself, without a setup script. */
    private fun assertShellCreated(activity: MainActivity) {
        val shell = created.single()
        assertEquals("main-android", shell.id)
        assertSame(activity, shell.context)
        assertEquals(WorkingMode.ANDROID, shell.request?.workingMode)
        assertEquals(false, shell.request?.setup)
        assertEquals(false, shell.request?.newSession)
    }

    @Test
    fun returningToAScreenWithoutShellsEndsItEvenWhileAnAgentRuns() {
        val activity = open()
        compose.runOnIdle {
            controller!!.pause().stop()
            state.value = SessionService.SessionState(
                mapOf("agent_task" to shell(WorkingMode.ALPINE, SessionKind.HEADLESS)), "agent_task",
            )
            controller!!.restart().start().resume().visible()
        }
        compose.waitForIdle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun closingTheLastShellEndsTheScreenInsteadOfShowingTheAgentPty() {
        val agent = shell(WorkingMode.ALPINE, SessionKind.HEADLESS)
        val activity = open()
        compose.runOnIdle {
            state.value = SessionService.SessionState(mapOf("agent_task" to agent), "agent_task")
        }
        compose.waitForIdle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun everyConnectionPublishesANewAttachmentEvenForTheSameBinder() {
        val activity = open()
        val first = activity.attachGeneration
        compose.runOnIdle {
            controller!!.pause().stop()
            assertNull(activity.sessionBinder)
            assertEquals(first, activity.attachGeneration)
        }
        compose.runOnIdle { controller!!.restart().start().resume().visible() }
        compose.waitForIdle()
        compose.runOnIdle {
            // Every connection advances it. Robolectric may deliver onStart more than once here.
            assertTrue(activity.attachGeneration > first)
            assertSame(binder, activity.sessionBinder)
            assertSame(binder.getSession("main-android"), activity.terminalView?.currentSession)
        }
    }

    @Test
    fun aFinishedSetupStaysReadableUntilEnterIsPressed() {
        val setup = shell(WorkingMode.ALPINE).copy(closeOnDetachedExit = true)
        `when`(setup.terminal.isRunning).thenReturn(false)
        state.value = SessionService.SessionState(mapOf("setup" to setup), "setup")
        val activity = open()
        val backend = requireNotNull(activity.terminalView).mClient as TerminalBackEnd
        compose.runOnIdle { backend.onSessionFinished(setup.terminal) }
        verify(binder, never()).terminateSession(anyString())
        compose.runOnIdle {
            assertFalse(activity.isFinishing)
            assertSame(setup.terminal, activity.terminalView?.currentSession)
        }

        val enter = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)
        compose.runOnIdle { assertTrue(backend.onKeyDown(KeyEvent.KEYCODE_ENTER, enter, setup.terminal)) }
        verify(binder).terminateSession("setup")
    }
}

/** The ANSI colors follow the background that the text is drawn on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [32], application = Application::class)
class TerminalAnsiPaletteTest {
    private var previousApplication: Application? = null
    private lateinit var appearance: TerminalAppearance
    private lateinit var view: TerminalView
    private lateinit var emulator: TerminalEmulator

    // The first sixteen entries of the terminal's built-in color table.
    private val stock = intArrayOf(
        0xFF000000.toInt(), 0xFFCD0000.toInt(), 0xFF00CD00.toInt(), 0xFFCDCD00.toInt(),
        0xFF6495ED.toInt(), 0xFFCD00CD.toInt(), 0xFF00CDCD.toInt(), 0xFFE5E5E5.toInt(),
        0xFF7F7F7F.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFFFFFF00.toInt(),
        0xFF5C5CFF.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(), 0xFFFFFFFF.toInt(),
    )

    private val colors get() = emulator.mColors.mCurrentColors

    @Before
    fun initialize() {
        previousApplication = com.rk.libcommons.application
        val application: Application = RuntimeEnvironment.getApplication()
        com.rk.libcommons.application = application
        appearance = TerminalAppearance()
        view = TerminalView(application, null)
        emulator = emulator()
        view.mEmulator = emulator
    }

    @After
    fun restore() {
        try {
            // TerminalColors.COLOR_SCHEME is shared by every emulator in this process.
            appearance.bitmap = null
            appearance.darkText = false
            appearance.setPalette(view, darkTheme = true)
        } finally {
            com.rk.libcommons.application = previousApplication
        }
    }

    private fun emulator() = TerminalEmulator(
        mock(TerminalSession::class.java), 40, 24, 10, 20, 100, HeadlessTerminalSessionClient,
    )

    private fun isDark(color: Int) = ColorUtils.calculateLuminance(color) < 0.5
    private fun contrastOnWhite(color: Int) = 1.05 / (ColorUtils.calculateLuminance(color) + 0.05)
    private fun ansi(colors: IntArray = this.colors) = colors.copyOfRange(0, 16)

    @Test
    fun aLightBackgroundGetsDarkAnsiColorsAndTheDarkThemeGetsTheDefaultsBack() {
        appearance.setPalette(view, darkTheme = false)
        assertEquals(0xFFFFFFFF.toInt(), colors[TextStyle.COLOR_INDEX_BACKGROUND])
        assertTrue(isDark(colors[7]))
        assertTrue(isDark(colors[15]))
        for (index in 0 until 16) {
            assertTrue("ANSI $index has ${contrastOnWhite(colors[index])} on white",
                contrastOnWhite(colors[index]) >= 4.5)
        }
        val light = ansi()

        // A shell reset, and the next emulator, follow the theme instead of the dark table.
        emulator.mColors.reset()
        assertArrayEquals(light, ansi())
        assertArrayEquals(light, ansi(emulator().mColors.mCurrentColors))

        appearance.setPalette(view, darkTheme = true)
        assertArrayEquals(stock, ansi())
        assertArrayEquals(stock, TerminalColors.COLOR_SCHEME.mDefaultColors.copyOfRange(0, 16))
        assertFalse(isDark(colors[7]))
        assertFalse(isDark(colors[15]))
    }

    @Test
    fun aLightWallpaperUnderADarkThemeAlsoGetsDarkAnsiColors() {
        appearance.darkText = true
        appearance.wallAlpha = 1f
        appearance.bitmap = ImageBitmap(1, 1)
        appearance.setPalette(view, darkTheme = true)
        assertTrue(isDark(colors[7]))
        assertTrue(isDark(colors[15]))
    }
}

/** The installation belongs to a scope that outlives the screen which requested it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class TerminalInstallControllerTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** Stands in for the installer: every call is counted and each run waits to be released. */
    private class FakeInstaller(
        private val status: EmbeddedRuntimeInstaller.InstallStatus =
            EmbeddedRuntimeInstaller.InstallStatus(true, true, "ready"),
        private val waitsForRelease: Boolean = true,
    ) {
        var checks = 0
        var runs = 0
        var abandoned = 0
        var distribution: String? = null
        var report: (suspend (EmbeddedRuntimeInstaller.RuntimeInstallProgress) -> Unit)? = null
        private val releases = Channel<Unit>(Channel.UNLIMITED)

        val isReady: (Context, TerminalDistribution.Spec) -> Boolean = { _, _ -> checks++; false }

        val install: suspend (
            Context,
            TerminalDistribution.Spec,
            suspend (EmbeddedRuntimeInstaller.RuntimeInstallProgress) -> Unit,
        ) -> EmbeddedRuntimeInstaller.InstallStatus = { _, target, progress ->
            distribution = target.id
            report = progress
            progress(EmbeddedRuntimeInstaller.RuntimeInstallProgress("downloading", target.id, "half", progress = 0.5))
            runs++
            if (waitsForRelease) {
                try {
                    releases.receive()
                } catch (cancelled: CancellationException) {
                    abandoned++
                    throw cancelled
                }
            }
            status
        }

        suspend fun release() = releases.send(Unit)
    }

    private fun controller(fake: FakeInstaller) = TerminalInstallController(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), fake.isReady, fake.install,
    )

    private suspend fun await(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(10) }

    @Test
    fun aRecreatedScreenRejoinsTheInstallationItStartedBeforeRotating() = runBlocking<Unit> {
        val fake = FakeInstaller()
        val controller = controller(fake)
        controller.ensureReady(context, TerminalCommand(WorkingMode.ALPINE))
        await { fake.runs == 1 }
        assertEquals(0.5f, controller.state.value.progress)

        // The previous screen is gone; the next one asks for the same request while it runs.
        val restored = TerminalCommand(WorkingMode.ALPINE)
        controller.ensureReady(context, restored)
        fake.release()
        val ready = withTimeout(10_000) { controller.state.first { it.ready } }
        assertSame(restored, ready.request)
        assertEquals(1, fake.checks)
        assertEquals(1, fake.runs)
        assertEquals(0, fake.abandoned)

        // A request that is ready does not repeat the finished work.
        val again = TerminalCommand(WorkingMode.ALPINE)
        controller.ensureReady(context, again)
        assertSame(again, controller.state.value.request)
        assertTrue(controller.state.value.ready)
    }

    @Test
    fun aFinishedPreparationIsCheckedAgainOnceItsSessionIsOpen() = runBlocking<Unit> {
        val fake = FakeInstaller()
        val controller = controller(fake)
        controller.ensureReady(context, TerminalCommand(WorkingMode.ALPINE))
        await { fake.runs == 1 }
        fake.release()
        withTimeout(10_000) { controller.state.first { it.ready } }

        // Another request leaves the finished one alone.
        controller.clearIfMatches(TerminalCommand(WorkingMode.UBUNTU))
        assertTrue(controller.state.value.ready)
        controller.clearIfMatches(TerminalCommand(WorkingMode.ALPINE))
        assertEquals(InstallUiState(), controller.state.value)

        controller.ensureReady(context, TerminalCommand(WorkingMode.ALPINE))
        await { fake.runs == 2 }
        fake.release()
        withTimeout(10_000) { controller.state.first { it.ready } }
    }

    @Test
    fun cancellingAbandonsTheRunAndIgnoresItsLateProgress() = runBlocking<Unit> {
        val fake = FakeInstaller()
        val controller = controller(fake)
        controller.ensureReady(context, TerminalCommand(WorkingMode.ALPINE))
        await { fake.runs == 1 }
        val late = requireNotNull(fake.report)
        controller.cancel()
        assertEquals(InstallUiState(), controller.state.value)
        await { fake.abandoned == 1 }

        controller.ensureReady(context, TerminalCommand(WorkingMode.ALPINE))
        await { fake.runs == 2 }
        // The cancelled run reports from its installer thread after a new one has started.
        late(EmbeddedRuntimeInstaller.RuntimeInstallProgress("verifying", "alpine", "late", progress = 0.9))
        assertEquals(0.5f, controller.state.value.progress)
        fake.release()
        withTimeout(10_000) { controller.state.first { it.ready } }
        assertEquals(1f, controller.state.value.progress)
    }

    @Test
    fun aFailureWaitsForAnExplicitRetry() = runBlocking<Unit> {
        val fake = FakeInstaller(
            status = EmbeddedRuntimeInstaller.InstallStatus(false, false, "not enough space"),
            waitsForRelease = false,
        )
        val controller = controller(fake)
        controller.ensureReady(context, TerminalCommand(WorkingMode.UBUNTU))
        val failed = withTimeout(10_000) { controller.state.first { it.error != null } }
        assertEquals("not enough space", failed.error)
        assertFalse(failed.ready)

        // A recreated screen shows the same failure instead of starting over.
        controller.ensureReady(context, TerminalCommand(WorkingMode.UBUNTU))
        assertEquals("not enough space", controller.state.value.error)
        assertEquals(1, fake.runs)

        controller.ensureReady(context, TerminalCommand(WorkingMode.UBUNTU), forceRetry = true)
        val retried = withTimeout(10_000) { controller.state.first { it.error != null } }
        assertEquals("not enough space", retried.error)
        assertEquals(2, fake.runs)
    }

    @Test
    fun anotherRequestReplacesTheRunningOne() = runBlocking<Unit> {
        val fake = FakeInstaller()
        val controller = controller(fake)
        controller.ensureReady(context, TerminalCommand(WorkingMode.ALPINE))
        await { fake.runs == 1 }
        val ubuntu = TerminalCommand(WorkingMode.UBUNTU)
        controller.ensureReady(context, ubuntu)
        await { fake.runs == 2 && fake.abandoned == 1 }
        assertSame(ubuntu, controller.state.value.request)
        assertEquals("ubuntu", fake.distribution)
        fake.release()
        assertTrue(withTimeout(10_000) { controller.state.first { it.ready } }.ready)
    }

    @Test
    fun anAndroidShellNeedsNoInstallation() = runBlocking<Unit> {
        val fake = FakeInstaller()
        val controller = controller(fake)
        controller.ensureReady(context, TerminalCommand(WorkingMode.ANDROID))
        assertTrue(withTimeout(10_000) { controller.state.first { it.ready } }.ready)
        assertEquals(0, fake.checks)
        assertEquals(0, fake.runs)
    }
}
