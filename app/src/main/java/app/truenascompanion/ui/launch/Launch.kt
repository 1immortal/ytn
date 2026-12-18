package app.truenascompanion.ui.launch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 1.13.0: where the app opens and when it reloads.
 *
 * - Reopening the app after it was closed starts on Home with fresh data. "Closed" includes Android ending the app in
 *   the background, and also Android dropping just the screen while the process lives on (a running alert or transfer
 *   service keeps the process alive for days, so a new process is not a reliable sign). With "Remember last screen" on,
 *   Android's saved screen is restored as before.
 * - A rotation or other configuration change keeps the screen (it isn't a reopen), and so does a screen that Android
 *   rebuilds within [ReturnRefreshTracker.THRESHOLD_MS] of the app going to the background.
 * - Coming back after [ReturnRefreshTracker.THRESHOLD_MS] or more in the background reloads the screen's data.
 * - Coming back to a screen that stayed alive after [ReturnRefreshTracker.HOME_RESET_THRESHOLD_MS] or more in the
 *   background opens Home with fresh data, unless "Remember last screen" is on. A notification, widget or shortcut
 *   that opens a specific screen still wins.
 */
object LaunchPolicy {
    /**
     * Whether the activity should restore its saved state. [hasSavedState]: Android handed one over.
     * [firstActivityInProcess]: this is the first MainActivity of this process (the process was ended and restarted).
     * [awayMs]: how long the app has been in the background, or null when it wasn't (a rotation or other change while
     * it was on screen).
     */
    fun restoreSavedState(hasSavedState: Boolean, firstActivityInProcess: Boolean, awayMs: Long?, rememberLastScreen: Boolean): Boolean =
        hasSavedState && (rememberLastScreen || (!firstActivityInProcess && (awayMs == null || awayMs < ReturnRefreshTracker.THRESHOLD_MS)))

    /**
     * Coming back to a screen Android kept alive (onStart without onCreate, the usual case on a phone with free
     * memory, even hours later). [awayMs]: how long the app was in the background, or null when it wasn't.
     * [deepLink]: a notification, widget or shortcut is opening a specific screen.
     */
    fun warmReturn(awayMs: Long?, rememberLastScreen: Boolean, deepLink: Boolean): WarmReturn = when {
        awayMs == null || awayMs < ReturnRefreshTracker.THRESHOLD_MS -> WarmReturn.STAY
        awayMs >= ReturnRefreshTracker.HOME_RESET_THRESHOLD_MS && !rememberLastScreen && !deepLink -> WarmReturn.HOME
        else -> WarmReturn.REFRESH
    }

    /** True when the setting decides the outcome (so it must be read); false when the answer is "restore" anyway. */
    fun needsSetting(hasSavedState: Boolean, firstActivityInProcess: Boolean, awayMs: Long?): Boolean =
        hasSavedState && !restoreSavedState(true, firstActivityInProcess, awayMs, rememberLastScreen = false)
}

/** Marks the first MainActivity of this process. */
object ProcessStart {
    @Volatile private var activityCreated = false

    /** True only for the first call in this process. */
    @Synchronized fun firstActivity(): Boolean = (!activityCreated).also { activityCreated = true }
}

/** What a return to a screen that stayed alive (a warm return) should do. */
enum class WarmReturn {
    /** Away only briefly, or not away at all (a rotation): stay, no reload. */
    STAY,
    /** Stay on the current screen and reload its data. */
    REFRESH,
    /** Go back to Home (which loads fresh data). */
    HOME,
}

/** Counts "came back after a while" moments; screens reload their data when the count goes up. */
class ReturnRefreshTracker(private val thresholdMs: Long = THRESHOLD_MS) {
    private var backgroundAt: Long? = null
    private val _returns = MutableStateFlow(0L)
    val returns: StateFlow<Long> = _returns.asStateFlow()

    /** The app went to the background (not a rotation). [now] is a monotonic clock (elapsedRealtime). */
    @Synchronized fun onBackground(now: Long) { backgroundAt = now }

    /** How long the app has been in the background at [now], or null when it isn't (or never was). */
    @Synchronized fun awayMs(now: Long): Long? = backgroundAt?.let { now - it }

    /** The app is visible again; returns true (and bumps [returns]) when it was away for at least the threshold. */
    @Synchronized fun onForeground(now: Long): Boolean {
        val at = backgroundAt ?: return false
        backgroundAt = null
        val refresh = shouldRefresh(at, now, thresholdMs)
        if (refresh) _returns.update { it + 1 }
        return refresh
    }

    companion object {
        /** Same as the repository's background grace: after this the NAS connection was closed anyway. */
        const val THRESHOLD_MS = 30_000L

        /**
         * A warm return after this long opens Home (unless "Remember last screen" is on). Shorter returns keep the
         * screen, so switching away briefly (copying an API key, reading release notes) doesn't lose your place.
         */
        const val HOME_RESET_THRESHOLD_MS = 5 * 60_000L

        fun shouldRefresh(backgroundAt: Long?, now: Long, thresholdMs: Long = THRESHOLD_MS): Boolean =
            backgroundAt != null && now - backgroundAt >= thresholdMs
    }
}

/** The app-wide tracker MainActivity feeds. */
object ReturnRefresh {
    val tracker = ReturnRefreshTracker()
}

/**
 * Calls [onRefresh] each time the app comes back from a long enough background stay while this screen is shown.
 * Not on first composition: a screen that just opened loads its data anyway.
 */
@Composable
fun RefreshOnReturn(tracker: ReturnRefreshTracker = ReturnRefresh.tracker, onRefresh: () -> Unit) {
    val returns by tracker.returns.collectAsState()
    val seen = remember(tracker) { mutableLongStateOf(tracker.returns.value) }
    val latest by rememberUpdatedState(onRefresh)
    LaunchedEffect(returns) {
        if (returns != seen.longValue) {
            seen.longValue = returns
            latest()
        }
    }
}

/**
 * Asks the UI to go back to Home after a long warm return. MainActivity posts requests; AppRoot handles them (it waits
 * a moment first, so a deep link delivered just after onStart can still take precedence).
 */
object HomeReset {
    class Request(val id: Long)

    private var nextId = 0L
    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()
    private var deepLinkNoted = false
    private var left = 0L

    /** Counts trips to the background, so a decision that finishes after the app left again is dropped. */
    @get:Synchronized @set:Synchronized var leftCount: Long
        get() = left
        private set(v) { left = v }

    /** A warm return that should open Home. [sinceLeft]: [leftCount] when the decision started. */
    @Synchronized fun request(sinceLeft: Long = left) { if (!deepLinkNoted && sinceLeft == left) _request.value = Request(++nextId) }

    /** A deep link (notification, widget, shortcut) arrived: it decides the screen, so drop any Home request. */
    @Synchronized fun noteDeepLink() { deepLinkNoted = true; _request.value = null }

    /** True when a deep link arrived since the last check. Clears the note. */
    @Synchronized fun takeDeepLinkNote(): Boolean = deepLinkNoted.also { deepLinkNoted = false }

    /** The app left the foreground: a request nobody handled any more doesn't matter. */
    @Synchronized fun dropPending() { _request.value = null; left++ }

    /** The request was handled (or dropped). */
    @Synchronized fun clear(r: Request) { if (_request.value === r) _request.value = null }
}

/** The part of going back to Home that can wait a moment for a deep link (pure, for tests). */
object HomeResetDecision {
    fun goHome(rememberLastScreen: Boolean, deepLinkNoted: Boolean, deepLinkPending: Boolean): Boolean =
        !rememberLastScreen && !deepLinkNoted && !deepLinkPending
}

/** Counts Home resets; AppRoot builds a fresh navigation state for each new count, which starts on Home. */
object HomeResetSignal {
    /** How long a Home request waits, so a deep link that arrives just after onStart can still cancel it. */
    const val DEEP_LINK_GRACE_MS = 700L

    private val _resets = MutableStateFlow(0L)
    val resets: StateFlow<Long> = _resets.asStateFlow()

    fun reset() { _resets.update { it + 1 } }
}
