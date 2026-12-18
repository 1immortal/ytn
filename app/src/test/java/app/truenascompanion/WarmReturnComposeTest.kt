package app.truenascompanion

import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.truenascompanion.ui.launch.HomeResetDecision
import app.truenascompanion.ui.launch.LaunchPolicy
import app.truenascompanion.ui.launch.WarmReturn
import app.truenascompanion.ui.theme.TrueNasTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Coming back after a long time to a screen that stayed alive: Home unless "Remember last screen" is on.
 * Uses the same "fresh navigation state per reset" approach as AppRoot (key around rememberNavController).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = android.app.Application::class)
class WarmReturnComposeTest {
    @get:Rule val rule = createComposeRule()

    private var resets = androidx.compose.runtime.mutableLongStateOf(0L)
    private lateinit var nav: NavHostController

    private fun start() {
        rule.setContent {
            TrueNasTheme {
                key(resets.longValue) {
                    val n = rememberNavController()
                    androidx.compose.runtime.SideEffect { nav = n }
                    NavHost(navController = n, startDestination = "dashboard") {
                        composable("dashboard") { Text("Home page") }
                        composable("system") { Text("System page") }
                        composable("system_page/updates") { Text("Update page") }
                        composable("storage") { Text("Storage page") }
                        composable("disk/sda") { Text("Disk page") }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun go(vararg routes: String) {
        rule.runOnIdle { routes.forEach { nav.navigate(it) } }
        rule.waitForIdle()
    }

    /** What MainActivity + HomeResetEffect decide for a warm return of [awayMs]. */
    private fun warmReturn(awayMs: Long, rememberLastScreen: Boolean, deepLink: Boolean = false) {
        if (LaunchPolicy.warmReturn(awayMs, rememberLastScreen, deepLink) == WarmReturn.HOME &&
            HomeResetDecision.goHome(rememberLastScreen, deepLink, deepLink)
        ) {
            resets.longValue++
        }
        rule.waitForIdle()
    }

    @Test fun twoHoursAwayOnTheUpdateScreenOpensHome() {
        start()
        go("system", "system_page/updates")
        rule.onNodeWithText("Update page").assertIsDisplayed()
        warmReturn(2 * 3_600_000L, rememberLastScreen = false)
        rule.onNodeWithText("Home page").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals("dashboard", nav.currentDestination?.route)
            assertEquals("nothing left under Home", "dashboard", nav.previousBackStackEntry?.destination?.route ?: "dashboard")
        }
    }

    @Test fun nestedStorageScreenAlsoGoesHome() {
        start()
        go("storage", "disk/sda")
        rule.onNodeWithText("Disk page").assertIsDisplayed()
        warmReturn(10 * 60_000L, rememberLastScreen = false)
        rule.onNodeWithText("Home page").assertIsDisplayed()
    }

    @Test fun rememberLastScreenKeepsTheUpdateScreen() {
        start()
        go("system", "system_page/updates")
        warmReturn(2 * 3_600_000L, rememberLastScreen = true)
        rule.onNodeWithText("Update page").assertIsDisplayed()
    }

    @Test fun shortReturnAndDeepLinkKeepTheScreen() {
        start()
        go("system", "system_page/updates")
        warmReturn(2 * 60_000L, rememberLastScreen = false)
        rule.onNodeWithText("Update page").assertIsDisplayed()
        warmReturn(2 * 3_600_000L, rememberLastScreen = false, deepLink = true)
        rule.onNodeWithText("Update page").assertIsDisplayed()
    }
}
