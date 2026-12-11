package app.truenascompanion.screenshots

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.truenascompanion.data.model.AppInfo
import app.truenascompanion.data.model.AppState
import app.truenascompanion.data.store.AppearanceSettings
import app.truenascompanion.data.store.ThemeMode
import app.truenascompanion.ui.apps.AppCard
import app.truenascompanion.ui.components.SectionTitle
import app.truenascompanion.ui.system.AppearanceSection
import app.truenascompanion.ui.system.StartScreenSection
import app.truenascompanion.ui.theme.TrueNasTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 1.13.0: the "Remember last screen" setting and the TrueNAS 27 "needs attention" line on app cards. Example data only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = android.app.Application::class)
class V1130ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/screenshots").apply { mkdirs() }
    private fun out(name: String) = File(dir, "v1130_$name.png").absolutePath

    private fun shot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1f)) {
                TrueNasTheme(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT, dynamicColor = false) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) { content() }
                }
            }
        }
        repeat(8) { rule.mainClock.advanceTimeBy(250); shadowOf(android.os.Looper.getMainLooper()).idle() }
        rule.onRoot().captureRoboImage(out(name))
    }

    @Composable private fun AppearancePage(remember: Boolean) = Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearanceSection(AppearanceSettings(ThemeMode.SYSTEM, dynamicColor = false), onTheme = {}, onDynamic = {})
        SectionTitle("When you open YTN")
        StartScreenSection(rememberLastScreen = remember, onRememberLastScreen = {})
    }

    @Test fun appearancePageRememberOffDark() = shot("appearance_remember_off_dark") { AppearancePage(remember = false) }
    @Test fun appearancePageRememberOnLight() = shot("appearance_remember_on_light", dark = false) { AppearancePage(remember = true) }

    private val nextcloud = AppInfo(
        name = "nextcloud", state = AppState.RUNNING, version = "31.0.9_2.1.4", upgradeAvailable = false,
        imageUpdatesAvailable = false, description = "Files, calendar and contacts", portalUrl = "http://nas.local:30027",
        containers = 3, actionRequired = true,
    )

    @Test fun appCardNeedsAttention() = shot("app_action_required") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppCard(nextcloud, null, null, false, {}, {})
            AppCard(nextcloud.copy(name = "jellyfin", version = "10.11.0_1.2.3", actionRequired = false, containers = 1), null, null, false, {}, {})
        }
    }
}
