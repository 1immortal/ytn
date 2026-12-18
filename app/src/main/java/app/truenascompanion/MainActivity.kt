package app.truenascompanion

import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.truenascompanion.data.store.AppearanceSettings
import app.truenascompanion.notify.DeepLink
import app.truenascompanion.ui.AppRoot
import app.truenascompanion.ui.launch.LaunchPolicy
import app.truenascompanion.ui.launch.ProcessStart
import app.truenascompanion.ui.launch.ReturnRefresh
import app.truenascompanion.ui.theme.TrueNasTheme

/** FragmentActivity (not ComponentActivity) because BiometricPrompt needs it. */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        val container = (application as TrueNasApp).container
        // 1.13.0: reopening the app after it was closed starts on Home with fresh data, unless "Remember last screen"
        // is on. A rotation keeps the screen. 1.13.1: so does a screen Android rebuilds right after the app went to the
        // background, but not one rebuilt after a longer stay: the process can outlive the screen (alert and transfer
        // services keep it alive), so "same process" doesn't mean "never closed". The setting is read only when it matters.
        val first = ProcessStart.firstActivity()
        val away = ReturnRefresh.tracker.awayMs(SystemClock.elapsedRealtime())
        val hasState = savedInstanceState != null
        val restore = hasState && LaunchPolicy.restoreSavedState(
            hasSavedState = true, firstActivityInProcess = first, awayMs = away,
            rememberLastScreen = LaunchPolicy.needsSetting(true, first, away) && rememberLastScreenNow(container),
        )
        super.onCreate(if (restore) savedInstanceState else null)
        // Not when Android handed back an old state we dropped: the intent is then the one this screen was first opened with.
        if (savedInstanceState == null) handleIntent(intent)
        applyPrivacy(container)
        setContent {
            val appearance by container.settings.appearance.collectAsStateWithLifecycle(initialValue = AppearanceSettings())
            TrueNasTheme(themeMode = appearance.themeMode, dynamicColor = appearance.dynamicColor) {
                AppRoot()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val c = (application as TrueNasApp).container
        app.truenascompanion.data.net.LocalNetworkAccess.refresh(this)
        c.appLock.onForeground()
        c.repository.setForeground(true)
        c.wear.resend()
        // 1.13.0: back after ~30 s or more: the screen on show reloads its data (see RefreshOnReturn).
        // How long the app was away, read before onForeground forgets it. elapsedRealtime keeps counting in deep sleep.
        val now = SystemClock.elapsedRealtime()
        val away = ReturnRefresh.tracker.awayMs(now)
        ReturnRefresh.tracker.onForeground(now)
        // Coming back to a screen that stayed alive (no onCreate): after 5 min or more in the background, open Home
        // unless "Remember last screen" is on. A notification, widget or shortcut that opens a screen wins.
        if (away != null && away >= app.truenascompanion.ui.launch.ReturnRefreshTracker.HOME_RESET_THRESHOLD_MS) {
            val sinceLeft = app.truenascompanion.ui.launch.HomeReset.leftCount
            lifecycleScope.launch {
                val remember = kotlinx.coroutines.withTimeoutOrNull(1_000) { c.settings.rememberLastScreen.first() } ?: false
                // onNewIntent (notification, widget, shortcut) normally runs before onStart, so the link is already known.
                val deepLink = c.deepLinks.value != null || app.truenascompanion.ui.launch.HomeReset.takeDeepLinkNote()
                if (app.truenascompanion.ui.launch.LaunchPolicy.warmReturn(away, remember, deepLink) == app.truenascompanion.ui.launch.WarmReturn.HOME) {
                    app.truenascompanion.ui.launch.HomeReset.request(sinceLeft)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Rotation stops/starts the activity within milliseconds; the repository waits 30 s before closing the socket.
        val c = (application as TrueNasApp).container
        if (!isChangingConfigurations) {
            c.appLock.onBackground()
            ReturnRefresh.tracker.onBackground(SystemClock.elapsedRealtime())
            // Forget deep links of the visit that just ended.
            app.truenascompanion.ui.launch.HomeReset.takeDeepLinkNote()
            app.truenascompanion.ui.launch.HomeReset.dropPending()
        }
        c.repository.setForeground(false)
    }

    /**
     * Recents privacy: on Android 13+ the app-switcher preview is simply disabled while the lock is on; older versions
     * only have FLAG_SECURE (which also blocks screenshots), so it's used while the lock is on and the privacy option
     * is enabled. The lock screen itself is always FLAG_SECURE, and so are screens showing secrets (1.7.1).
     */
    private fun applyPrivacy(container: AppContainer) {
        lifecycleScope.launch {
            combine(container.appLock.locked, container.appLock.settings, app.truenascompanion.ui.components.SecureWindow.requests) { locked, s, secrets ->
                Triple(locked, s, secrets > 0)
            }.collect { (locked, s, secretOnScreen) ->
                val hide = s?.enabled == true && s.privacyScreen
                // 1.7.1 (security M-4): screens with secrets are always FLAG_SECURE, whatever the lock setting.
                val secure = locked || secretOnScreen || (hide && Build.VERSION.SDK_INT < 33)
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!hide)
            }
        }
    }

    /** Blocking read of the setting (at most 1 s; default off). Only used when Android restores a closed app. */
    private fun rememberLastScreenNow(container: AppContainer): Boolean =
        runCatching { runBlocking { withTimeoutOrNull(1_000) { container.settings.rememberLastScreen.first() } } }.getOrNull() ?: false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // 1.7.1 (security M-2): only intents signed by the app itself may switch servers or preselect a target.
        val link = app.truenascompanion.notify.DeepLinkGuard.parse(this, intent)
        runCatching {
            intent?.removeExtra(DeepLink.EXTRA_DESTINATION)
            intent?.removeExtra(DeepLink.EXTRA_ARG)
            intent?.removeExtra(app.truenascompanion.notify.DeepLinkGuard.EXTRA_SIG)
        }
        if (link != null) {
            (application as TrueNasApp).container.deepLinks.value = link
            // A deep link decides the screen: don't let a long-return Home request override it.
            app.truenascompanion.ui.launch.HomeReset.noteDeepLink()
        }
    }
}
