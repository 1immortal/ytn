package app.truenascompanion

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.truenascompanion.data.store.ThemeMode
import app.truenascompanion.ui.launch.RefreshOnReturn
import app.truenascompanion.ui.launch.ReturnRefreshTracker
import app.truenascompanion.ui.system.StartScreenSection
import app.truenascompanion.ui.theme.TrueNasTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.13.0: screens reload when the app comes back after ~30 s, and the "Remember last screen" setting. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = android.app.Application::class)
class V1130ComposeTest {
    @get:Rule val rule = createComposeRule()

    @Test fun refreshesOnlyOnALongEnoughReturn() {
        val tracker = ReturnRefreshTracker()
        val calls = mutableIntStateOf(0)
        tracker.onBackground(0); tracker.onForeground(60_000) // a return before the screen existed
        rule.setContent { Box { RefreshOnReturn(tracker) { calls.intValue++ } } }
        rule.waitForIdle()
        assertEquals("a screen that just opened loads by itself", 0, calls.intValue)

        tracker.onBackground(100_000); tracker.onForeground(110_000)
        rule.waitForIdle()
        assertEquals("10 s away: no reload", 0, calls.intValue)

        tracker.onBackground(200_000); tracker.onForeground(231_000)
        rule.waitForIdle()
        assertEquals("31 s away: one reload", 1, calls.intValue)

        tracker.onBackground(300_000); tracker.onForeground(900_000)
        rule.waitForIdle()
        assertEquals(2, calls.intValue)
    }

    @Test fun settingDescribesBothModes() {
        val on = mutableIntStateOf(0)
        var flipped: Boolean? = null
        rule.setContent {
            TrueNasTheme(themeMode = ThemeMode.DARK, dynamicColor = false) {
                StartScreenSection(rememberLastScreen = on.intValue == 1, onRememberLastScreen = { flipped = it })
            }
        }
        rule.onNodeWithText("Remember last screen").assertIsDisplayed()
        rule.onNodeWithText("Off: YTN opens on Home with fresh data", substring = true).assertIsDisplayed()
        on.intValue = 1
        rule.onNodeWithText("Reopens on the screen you left", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Remember last screen").performClick() // the whole row is the switch
        assertEquals(false, flipped)
    }
}
