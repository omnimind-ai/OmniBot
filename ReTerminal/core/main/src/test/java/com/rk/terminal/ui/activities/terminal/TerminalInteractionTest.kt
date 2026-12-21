package com.rk.terminal.ui.activities.terminal

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import com.rk.settings.Settings
import com.rk.settings.WorkingMode
import com.rk.terminal.TerminalHost
import com.rk.terminal.service.SessionService
import com.rk.terminal.service.HeadlessTerminalSessionClient
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TextStyle
import java.util.Locale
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
}
