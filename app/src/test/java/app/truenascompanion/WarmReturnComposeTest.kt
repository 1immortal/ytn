package app.truenascompanion

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.truenascompanion.ui.launch.HomeResetDecision
import app.truenascompanion.ui.launch.LaunchPolicy
import app.truenascompanion.ui.launch.WarmReturn
import app.truenascompanion.ui.theme.TrueNasTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Coming back after a long time to a screen that stayed alive: Home unless "Remember last screen" is on.
 * Mirrors AppRoot's structure: rememberNavController() is hoisted above LockGate (so locking keeps the current
 * screen), and both rememberNavController() and NavHost are keyed on the reset counter so NavHost re-attaches
 * the Activity's LifecycleOwner and screens keep collecting flows and responding to navigation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = android.app.Application::class)
class WarmReturnComposeTest {
    @get:Rule val rule = createComposeRule()

    private val resets = mutableLongStateOf(0L)
    private val locked = mutableStateOf(false)
    private val liveData = MutableStateFlow("Initial data")
    private lateinit var nav: NavHostController

    private fun start() {
        rule.setContent {
            TrueNasTheme {
                val r = resets.longValue
                val n = key(r) { rememberNavController() }
                androidx.compose.runtime.SideEffect { nav = n }
                if (locked.value) {
                    Text("Locked")
                } else {
                    key(r) {
                        NavHost(navController = n, startDestination = "dashboard") {
                            composable("dashboard") {
                                val label by liveData.collectAsStateWithLifecycle()
                                Text("Home page: $label")
                            }
                            composable("system") { Text("System page") }
                            composable("system_page/updates") { Text("Update page") }
                            composable("storage") { Text("Storage page") }
                            composable("disk/sda") { Text("Disk page") }
                        }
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
            rule.runOnIdle {
                runCatching { nav.popBackStack(nav.graph.id, inclusive = true) }
                resets.longValue++
            }
        }
        rule.waitForIdle()
    }

    @Test fun twoHoursAwayOnTheUpdateScreenOpensHome() {
        start()
        go("system", "system_page/updates")
        rule.onNodeWithText("Update page").assertIsDisplayed()
        warmReturn(2 * 3_600_000L, rememberLastScreen = false)
        rule.onNodeWithText("Home page: Initial data").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals("dashboard", nav.currentDestination?.route)
            assertEquals("nothing left under Home", "dashboard", nav.previousBackStackEntry?.destination?.route ?: "dashboard")
            assertEquals(Lifecycle.State.RESUMED, nav.currentBackStackEntry?.lifecycle?.currentState)
        }
    }

    @Test fun nestedStorageScreenAlsoGoesHome() {
        start()
        go("storage", "disk/sda")
        rule.onNodeWithText("Disk page").assertIsDisplayed()
        warmReturn(10 * 60_000L, rememberLastScreen = false)
        rule.onNodeWithText("Home page: Initial data").assertIsDisplayed()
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

    /**
     * Regression for the v1.13.2 resume freeze: without keying NavHost alongside rememberNavController(),
     * NavHost never re-ran DisposableEffect(lifecycleOwner) for the new controller, leaving destinations
     * stuck in CREATED so collectAsStateWithLifecycle() never updated and navigation stalled.
     */
    @Test fun warmReturnKeepsLifecycleActiveAndAllowsNavigation() {
        start()
        rule.onNodeWithText("Home page: Initial data").assertIsDisplayed()

        // Even when already on Home, repeated long warm returns must keep lifecycle RESUMED and flows live.
        warmReturn(10 * 60_000L, rememberLastScreen = false)
        liveData.value = "Fresh after 1st return"
        rule.waitForIdle()
        rule.onNodeWithText("Home page: Fresh after 1st return").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(Lifecycle.State.RESUMED, nav.currentBackStackEntry?.lifecycle?.currentState)
        }

        // Navigating away and returning again must stay responsive.
        go("storage", "disk/sda")
        rule.onNodeWithText("Disk page").assertIsDisplayed()
        warmReturn(15 * 60_000L, rememberLastScreen = false)
        liveData.value = "Fresh after 2nd return"
        rule.waitForIdle()
        rule.onNodeWithText("Home page: Fresh after 2nd return").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(Lifecycle.State.RESUMED, nav.currentBackStackEntry?.lifecycle?.currentState)
        }
    }

    @Test fun lockWithoutWarmReturnPreservesScreenAndWarmReturnWhileLockedOpensHome() {
        start()
        go("system", "system_page/updates")
        rule.onNodeWithText("Update page").assertIsDisplayed()

        // Locking and unlocking without a warm return keeps the screen.
        locked.value = true
        rule.waitForIdle()
        rule.onNodeWithText("Locked").assertIsDisplayed()
        locked.value = false
        rule.waitForIdle()
        rule.onNodeWithText("Update page").assertIsDisplayed()

        // A long warm return while locked resets to Home once unlocked, with active lifecycle.
        locked.value = true
        rule.waitForIdle()
        warmReturn(10 * 60_000L, rememberLastScreen = false)
        locked.value = false
        rule.waitForIdle()
        liveData.value = "Fresh after unlock"
        rule.waitForIdle()
        rule.onNodeWithText("Home page: Fresh after unlock").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(Lifecycle.State.RESUMED, nav.currentBackStackEntry?.lifecycle?.currentState)
        }
    }
}
