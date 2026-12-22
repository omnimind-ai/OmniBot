package com.rk.terminal.ui.activities.terminal

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.rk.settings.Settings
import com.rk.settings.WorkingMode
import com.rk.terminal.TerminalGlass
import com.rk.terminal.TerminalHost
import com.rk.terminal.service.HeadlessTerminalSessionClient
import com.rk.terminal.service.SessionKind
import com.rk.terminal.service.SessionService
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TextStyle
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [32], application = Application::class, qualifiers = "en-rUS-w390dp-h844dp")
class TerminalInteractionTest {
    class ChineseDarkHost : Application(), TerminalHost {
        override fun terminalContext(base: Context): Context =
            base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                setLocale(Locale.SIMPLIFIED_CHINESE)
            })

        override fun terminalDarkTheme() = true
        var glass = TerminalGlass.ULTRA
        override fun terminalGlass() = glass
    }

    @get:Rule val compose = createEmptyComposeRule()
    private var previousApplication: Application? = null
    private var previousToolbar = true
    private var controller: ActivityController<MainActivity>? = null
    private lateinit var binder: SessionService.SessionBinder

    @Before
    fun bindSessions() {
        val application = RuntimeEnvironment.getApplication()
        previousApplication = com.rk.libcommons.application
        com.rk.libcommons.application = application
        previousToolbar = Settings.toolbar
        binder = mock(SessionService.SessionBinder::class.java)
        val sessions = mapOf("main-android" to WorkingMode.ANDROID, "main1" to WorkingMode.ALPINE)
        // The native PTY is not available in a JVM test. Keep the real AndroidView and emulator.
        val records = sessions.mapValues { (id, mode) ->
            val session = mock(TerminalSession::class.java)
            val emulator = TerminalEmulator(session, 40, 24, 10, 20, 100, HeadlessTerminalSessionClient)
            `when`(session.emulator).thenReturn(emulator)
            `when`(session.isRunning).thenReturn(true)
            `when`(binder.getSession(id)).thenReturn(session)
            SessionService.Session(session, mode)
        }
        val state = MutableStateFlow(SessionService.SessionState(records, "main-android"))
        `when`(binder.sessionState).thenReturn(state)
        doAnswer {
            state.value = state.value.copy(selectedId = it.getArgument(0))
            Unit
        }.`when`(binder).selectSession(anyString())
        shadowOf(application).setComponentNameAndServiceForBindService(
            ComponentName(application, SessionService::class.java), binder
        )
    }

    private fun open(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller = activity
        compose.waitForIdle()
        return activity.get()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
        Settings.toolbar = previousToolbar
        com.rk.libcommons.application = previousApplication
    }

    @Test
    @Config(application = ChineseDarkHost::class)
    fun glassPressKeepsHitAreaCancelsAndRespectsHostChangeOnRestart() {
        val activity = open()
        val host = activity.application as ChineseDarkHost
        val button = compose.onNodeWithContentDescription("会话")
        val icon = compose.onNodeWithContentDescription("会话", useUnmergedTree = true)
        fun iconWidth() = icon.fetchSemanticsNode().boundsInRoot.width
        fun cancelPress(glass: Boolean) {
            button.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            val size = iconWidth()
            button.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(240)
            if (glass) Assert.assertTrue(iconWidth() > size)
            else Assert.assertEquals(size, iconWidth(), .1f)
            button.performTouchInput { cancel() }
            compose.waitForIdle()
            Assert.assertEquals(size, iconWidth(), .1f)
            compose.onNodeWithContentDescription("设置").assertIsNotDisplayed()
        }
        cancelPress(glass = true)
        compose.runOnIdle {
            val owner = requireNotNull(controller)
            owner.pause().stop()
            host.glass = TerminalGlass.OFF
            owner.restart().start().resume().visible()
        }
        cancelPress(glass = false)
        button.performClick()
        compose.onNodeWithContentDescription("设置").assertIsDisplayed()
        Assert.assertSame(binder.getSession("main-android"), activity.terminalView?.currentSession)
    }

    @Test
    fun glassSelectorAndSwitchUseOneActionPerRow() {
        open()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        val previousMode = Settings.working_Mode
        val previousBell = Settings.bell
        try {
            compose.onNodeWithText("Default shell").performClick()
            compose.onNodeWithText("Android shell").assertIsDisplayed().performClick()
            compose.waitForIdle()
            Assert.assertEquals(WorkingMode.ANDROID, Settings.working_Mode)
            compose.onNodeWithText("Appearance and controls").performClick()
            val bell = compose.onNodeWithText("Bell")
            bell.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(300)
            bell.performTouchInput { cancel() }
            compose.waitForIdle()
            Assert.assertEquals(previousBell, Settings.bell)
            bell.performClick()
            compose.waitForIdle()
            Assert.assertEquals(!previousBell, Settings.bell)
        } finally {
            Settings.working_Mode = previousMode
            Settings.bell = previousBell
        }
    }

    @Test
    @Config(sdk = [29], qualifiers = "zh-rCN-w320dp-h580dp-notnight")
    fun smallScreenWithoutPlatformBlurRetainsTheSheetAndKeyboard() {
        val activity = open()
        compose.onNodeWithContentDescription("新建会话").performClick()
        compose.onNodeWithText("Android 系统终端").performScrollTo().assertIsDisplayed()
        compose.onNode(hasContentDescription("返回") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Ctrl").assertIsDisplayed()
        Assert.assertNull(activity.pendingOpen)
    }

    @Test
    fun switchingClosesDrawerAndBackFromSettingsKeepsSession() {
        val activity = open()
        compose.onNodeWithText("Terminal").assertIsDisplayed()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithText("Session 1").performClick()
        compose.onNodeWithText("Alpine · Session 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Default shell").assertIsDisplayed()
        compose.onNodeWithText("Appearance and controls").performClick()
        compose.onNodeWithText("Text size").assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Default shell").assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Alpine · Session 1").assertIsDisplayed()
        compose.runOnIdle { Assert.assertSame(binder.getSession("main1"), activity.terminalView?.currentSession) }
    }

    @Test
    @Config(application = ChineseDarkHost::class, qualifiers = "en-rUS-w390dp-h844dp-notnight")
    fun hostLanguageAndPaletteOverrideDeviceDefaults() {
        val activity = open()
        Assert.assertEquals("zh", activity.resources.configuration.locales[0].language)
        compose.onNodeWithText("终端").assertIsDisplayed()
        compose.runOnIdle {
            val colors = requireNotNull(activity.terminalView?.mEmulator).mColors.mCurrentColors
            Assert.assertEquals(0xFF151515.toInt(), colors[TextStyle.COLOR_INDEX_BACKGROUND])
            Assert.assertEquals(0xFFF3F3F3.toInt(), colors[TextStyle.COLOR_INDEX_FOREGROUND])
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h844dp-night")
    fun darkChineseTerminalAndCloseConfirmation() {
        open()
        compose.onNodeWithText("终端").assertIsDisplayed()
        compose.onNodeWithContentDescription("会话").performClick()
        compose.onAllNodesWithContentDescription("关闭会话")[0].performClick()
        compose.onNodeWithText("关闭“主会话”？").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithText("默认终端").assertIsDisplayed()
        compose.onNodeWithText("外观与操作").performClick()
        compose.onNodeWithText("文字大小").assertIsDisplayed()
        verify(binder, never()).terminateSession(anyString())
    }

    @Test
    fun stopAndRestartAttachesTheSameSessionAndClearsHeldKeys() {
        val activity = open()
        val session = requireNotNull(binder.getSession("main-android"))
        compose.onNodeWithText("Ctrl").performClick().assertIsSelected()
        compose.runOnIdle {
            val host = requireNotNull(controller)
            host.pause().stop()
            Assert.assertNull(activity.terminalView)
            host.restart().start().resume().visible()
        }
        compose.onNodeWithText("Ctrl").assertIsNotSelected()
        compose.runOnIdle { Assert.assertSame(session, activity.terminalView?.currentSession) }
        compose.onNodeWithText("/").performClick()
        verify(session).write("/")
    }

    @Test
    fun swipingFromKeyToEditorInsertsTextWithoutExecutingIt() {
        open()
        val session = requireNotNull(binder.getSession("main-android"))
        compose.onNodeWithText("-").performTouchInput { swipeLeft(endX = -500f) }
        compose.onNode(hasSetTextAction()).performTextInput("echo test")
        compose.onNodeWithContentDescription("Insert text").performClick()
        verify(session).write("echo test")
        verify(session, never()).write("-")
        compose.onNodeWithContentDescription("Enter").assertIsDisplayed()
    }

    @Test
    fun hardwareShortcutsSwitchTheVisibleShellAndConfirmBeforeClosing() {
        val activity = open()
        fun shortcut(code: Int) = compose.runOnIdle {
            val view = requireNotNull(activity.terminalView)
            val event = KeyEvent(
                0L, 0L, KeyEvent.ACTION_DOWN, code, 0,
                KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON,
            )
            Assert.assertTrue(view.dispatchKeyEvent(event))
        }
        shortcut(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("Alpine · Session 1").assertIsDisplayed()
        shortcut(KeyEvent.KEYCODE_W)
        compose.onNodeWithText("Cancel").performClick()
        verify(binder, never()).terminateSession(anyString())
        shortcut(KeyEvent.KEYCODE_W)
        compose.onNodeWithText("Close session").performClick()
        verify(binder).terminateSession("main1")
    }

    @Test
    fun longPressLocksCtrlUntilTappedAgain() {
        val activity = open()
        compose.onNodeWithText("Ctrl").performTouchInput { longClick() }
        compose.runOnIdle {
            Assert.assertTrue(activity.modifiers.consumeCtrl())
            Assert.assertTrue(activity.modifiers.consumeCtrl())
        }
        compose.onNodeWithText("Ctrl").assertIsSelected().performClick().assertIsNotSelected()
        compose.onNodeWithText("Alt").performClick().assertIsSelected()
        compose.runOnIdle {
            Assert.assertTrue(activity.modifiers.consumeAlt())
            Assert.assertFalse(activity.modifiers.consumeAlt())
        }
    }

    @Test
    fun hiddenToolbarStillOpensDrawerAndBackDismissesItFirst() {
        Settings.toolbar = false
        val activity = open()
        compose.onNodeWithText("Terminal").assertDoesNotExist()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithContentDescription("Settings").assertIsNotDisplayed()
        Assert.assertFalse(activity.isFinishing)
    }

    @Test
    fun modifierKeysAndSessionDialogDoNotSendUnexpectedInput() {
        val activity = open()
        compose.onNodeWithText("Ctrl").performClick().assertIsSelected()
        compose.onNodeWithText("Ctrl").performClick().assertIsNotSelected()
        compose.onNodeWithText("/").performClick()
        verify(requireNotNull(binder.getSession("main-android"))).write("/")
        compose.onNodeWithContentDescription("New session").performClick()
        compose.onNodeWithText("Ubuntu Linux").assertIsDisplayed()
        compose.onNodeWithText("Android shell").performClick()
        compose.runOnIdle {
            Assert.assertFalse(activity.isFinishing)
            Assert.assertNull(activity.pendingOpen)
            verify(binder).createSession("main2", activity, WorkingMode.ANDROID, null)
        }
    }

    @Test
    fun stopAndRestartWithoutIntermediateFramesStillReattachesSession() {
        val activity = open()
        val session = requireNotNull(binder.getSession("main-android"))
        compose.mainClock.autoAdvance = false
        try {
            val host = requireNotNull(controller)
            host.pause().stop()
            Assert.assertNull(activity.terminalView)
            host.restart().start().resume().visible()
            compose.mainClock.advanceTimeByFrame()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        compose.runOnIdle { Assert.assertSame(session, activity.terminalView?.currentSession) }
        compose.onNodeWithText("/").performClick()
        verify(session).write("/")
    }

    @Test
    fun settingsRowsDoNotScaleElasticallyOnPressAndShowSectionHeadings() {
        open()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("General").assertIsDisplayed()
        compose.onNodeWithText("Environment & Permissions").assertIsDisplayed()

        val row = compose.onNodeWithText("Appearance and controls")
        val restingBounds = row.fetchSemanticsNode().boundsInRoot
        row.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(240)
        val pressedBounds = row.fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(restingBounds.width, pressedBounds.width, 0.5f)
        Assert.assertEquals(restingBounds.left, pressedBounds.left, 0.5f)
        Assert.assertEquals(restingBounds.top, pressedBounds.top, 0.5f)
        row.performTouchInput { cancel() }
        compose.waitForIdle()

        row.performClick()
        compose.onNodeWithText("Typography").assertIsDisplayed()
        compose.onNodeWithText("Background").assertIsDisplayed()
        compose.onNodeWithText("Feedback").assertIsDisplayed()
    }

    @Test
    fun drawerExcludesHeadlessAgentSessions() {
        val agent = mock(TerminalSession::class.java)
        val emulator = TerminalEmulator(agent, 40, 24, 10, 20, 100, HeadlessTerminalSessionClient)
        `when`(agent.emulator).thenReturn(emulator)
        `when`(agent.isRunning).thenReturn(true)
        val stateFlow = binder.sessionState as MutableStateFlow<SessionService.SessionState>
        stateFlow.value = stateFlow.value.copy(
            sessions = stateFlow.value.sessions +
                ("agent_worker" to SessionService.Session(agent, WorkingMode.ALPINE, kind = SessionKind.HEADLESS)),
        )

        open()
        compose.onNodeWithContentDescription("Session").performClick()
        compose.onNodeWithText("Main session").assertIsDisplayed()
        compose.onNodeWithText("Session 1").assertIsDisplayed()
        compose.onNodeWithText("agent_worker").assertDoesNotExist()
    }

    @Test
    fun omniSliderAdjustsFontSizeAndCommits() {
        val previousSize = Settings.terminal_font_size
        try {
            Settings.terminal_font_size = 12
            open()
            compose.onNodeWithContentDescription("Session").performClick()
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithText("Appearance and controls").performClick()
            compose.onNodeWithContentDescription("Text size")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(16f) }
            compose.waitForIdle()
            Assert.assertEquals(16, Settings.terminal_font_size)
        } finally {
            Settings.terminal_font_size = previousSize
        }
    }
}
