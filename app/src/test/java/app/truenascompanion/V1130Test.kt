package app.truenascompanion

import app.truenascompanion.data.api.API_ACCESS_DENIED_MESSAGE
import app.truenascompanion.data.api.Parsers
import app.truenascompanion.data.api.TrueNasException
import app.truenascompanion.data.api.WebSocketAuth
import app.truenascompanion.data.model.JobInfo
import app.truenascompanion.data.model.JobState
import app.truenascompanion.data.services.FieldKind
import app.truenascompanion.data.services.ServiceForms
import app.truenascompanion.data.services.ServiceKind
import app.truenascompanion.data.store.GlobalExport
import app.truenascompanion.ui.jobs.title
import app.truenascompanion.ui.launch.HomeReset
import app.truenascompanion.ui.launch.HomeResetDecision
import app.truenascompanion.ui.launch.LaunchPolicy
import app.truenascompanion.ui.launch.WarmReturn
import app.truenascompanion.ui.launch.ReturnRefreshTracker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 1.13.0: TrueNAS 27.0 support and "Remember last screen".
 *
 * TrueNAS 27 fixtures follow middleware tag TS-27.0.0 (`src/middlewared/middlewared/api/v27_0_0/`) and the API
 * changelog https://api.truenas.com/v27.0/changelog.html (changes since v25.10.5). 25.10 fixtures are the shapes of
 * `api/v25_10_5/`. Example data only.
 */
class V1130Test {
    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    // --- vm.device.nic_attach_choices (vm_device.py: VMDeviceNicAttachChoicesResult) ---

    @Test fun nicChoices2510AreTheKeys() {
        assertEquals(listOf("br0", "enp1s0"), Parsers.nicAttachChoices(obj("""{"enp1s0": "enp1s0", "br0": "br0"}""")))
    }

    @Test fun nicChoices27AreBridgesPlusMacvlanParents() {
        val r = Parsers.nicAttachChoices(obj("""{"BRIDGE": ["br0", "truenasbr0"], "MACVLAN": ["enp1s0", "br0"]}"""))
        assertEquals(listOf("br0", "enp1s0", "truenasbr0"), r)
        assertFalse("group names are not interfaces", "BRIDGE" in r || "MACVLAN" in r)
        assertEquals(emptyList<String>(), Parsers.nicAttachChoices(obj("""{"BRIDGE": [], "MACVLAN": []}""")))
        assertEquals(emptyList<String>(), Parsers.nicAttachChoices(null))
    }

    // --- pool.dataset.query: `comments` moved under `user_properties` in 27 (pool_dataset.py) ---

    private val prop = """{"value": "Family photos", "rawvalue": "Family photos", "parsed": "Family photos", "source": "LOCAL"}"""

    @Test fun datasetComments2510TopLevel() {
        val d = Parsers.dataset(obj("""{"id": "tank/photos", "name": "tank/photos", "pool": "tank", "type": "FILESYSTEM", "comments": $prop, "user_properties": {}}"""))
        assertEquals("Family photos", d.comments)
    }

    @Test fun datasetComments27UnderUserProperties() {
        val d = Parsers.dataset(obj("""{"id": "tank/photos", "name": "tank/photos", "pool": "tank", "type": "FILESYSTEM",
            "user_properties": {"comments": $prop, "quota_warning": {"value": "80", "rawvalue": "80", "parsed": 80, "source": "DEFAULT"}},
            "tier": null}"""))
        assertEquals("Family photos", d.comments)
        val none = Parsers.dataset(obj("""{"id": "tank/x", "pool": "tank", "user_properties": {"comments": {"value": "", "rawvalue": "", "parsed": "", "source": "DEFAULT"}}}"""))
        assertNull(none.comments)
    }

    // --- pool.query: `scan` is a typed PoolScan in 27 (pool_scrub.py), dates as {"$date": ms} ---

    @Test fun poolScan27Parses() {
        val p = Parsers.pool(obj("""{"id": 1, "name": "tank", "guid": "1", "status": "ONLINE", "healthy": true, "warning": false,
            "status_code": "OK", "status_detail": null, "size": 1000, "allocated": 400, "free": 600, "fragmentation": "3", "all_sed": false,
            "scan": {"function": "SCRUB", "state": "FINISHED", "start_time": {"${'$'}date": 1765000000000}, "end_time": {"${'$'}date": 1765003600000},
                "percentage": 100.0, "bytes_to_process": 400, "bytes_processed": 400, "bytes_issued": 400, "pause": null, "errors": 0,
                "total_secs_left": null}, "topology": {"data": [], "log": [], "cache": [], "spare": [], "special": [], "dedup": []}}"""))
        assertEquals("SCRUB", p.scanFunction); assertEquals("FINISHED", p.scanState)
        assertEquals(1765000000000L, p.scanStartMillis); assertEquals(1765003600000L, p.scanEndMillis)
        assertEquals(0L, p.scanErrors)
        val none = Parsers.pool(obj("""{"id": 2, "name": "new", "status": "ONLINE", "scan": null}"""))
        assertNull(none.scanFunction)
    }

    // --- app.query: `action_required` (27) ---

    @Test fun appActionRequired() {
        val base = """"name": "nextcloud", "id": "nextcloud", "state": "RUNNING", "upgrade_available": false, "image_updates_available": false,
            "custom_app": false, "human_version": "31.0.9_2.1.4", "version": "2.1.4", "metadata": {}, "active_workloads": {"containers": 3}"""
        assertTrue(Parsers.app(obj("""{$base, "action_required": true, "latest_app_version": "31.0.9", "latest_version": "2.1.4"}""")).actionRequired)
        assertFalse(Parsers.app(obj("""{$base, "action_required": false}""")).actionRequired)
        assertFalse("25.10 has no such field", Parsers.app(obj("{$base}")).actionRequired)
    }

    // --- smb.config: `enable_smb1` (25.10) became `minimum_protocol` (27, smb.py) ---

    private val smb2510 = obj("""{"id": 1, "netbiosname": "homenas", "netbiosalias": [], "workgroup": "WORKGROUP", "description": "",
        "enable_smb1": false, "unixcharset": "UTF-8", "localmaster": false, "syslog": false, "aapl_extensions": false, "admin_group": null,
        "guest": "nobody", "filemask": "DEFAULT", "dirmask": "DEFAULT", "ntlmv1_auth": false, "multichannel": false, "encryption": "DEFAULT",
        "bindip": [], "smb_options": "", "debug": false}""")
    private val smb27 = obj(smb2510.toString().replace("\"enable_smb1\":false", "\"minimum_protocol\":\"SMB2\",\"search_protocols\":[],\"stateful_failover\":false"))

    @Test fun smbFieldsFollowTheNas() {
        val old = ServiceForms.fields(ServiceKind.SMB, smb2510).map { it.key }
        assertTrue("enable_smb1" in old); assertFalse("minimum_protocol" in old)
        val new = ServiceForms.fields(ServiceKind.SMB, smb27).map { it.key }
        assertFalse("enable_smb1" in new); assertTrue("minimum_protocol" in new)
        // Every other field is the same on both.
        assertEquals(old - "enable_smb1", new - "minimum_protocol")
        val pick = ServiceForms.fields(ServiceKind.SMB, smb27).first { it.key == "minimum_protocol" }.kind as FieldKind.Pick
        assertEquals(listOf("SMB1", "SMB2", "SMB3"), pick.options.map { it.value })
    }

    @Test fun smbSaveOn27NeverSendsEnableSmb1() {
        val fields = ServiceForms.fields(ServiceKind.SMB, smb27)
        val draft = ServiceForms.toDraft(fields, smb27)
        assertEquals("untouched form sends nothing", JsonObject(emptyMap()), ServiceForms.changes(fields, smb27, draft))
        val edited = draft + ("minimum_protocol" to JsonPrimitive("SMB3")) + ("multichannel" to JsonPrimitive(true))
        val changes = ServiceForms.changes(fields, smb27, edited)
        assertEquals(setOf("minimum_protocol", "multichannel"), changes.keys)
        assertEquals("SMB3", (changes["minimum_protocol"] as JsonPrimitive).content)
        // Before 1.13.0 the 25.10 field list sent `enable_smb1: false`, which TrueNAS 27 rejects as an unknown field.
        val all = ServiceForms.fields(ServiceKind.SMB)
        assertTrue("enable_smb1" in ServiceForms.changes(all, smb27, ServiceForms.toDraft(all, smb27)).keys)
    }

    @Test fun smbSaveOn2510Unchanged() {
        val fields = ServiceForms.fields(ServiceKind.SMB, smb2510)
        val draft = ServiceForms.toDraft(fields, smb2510) + ("enable_smb1" to JsonPrimitive(true))
        assertEquals(setOf("enable_smb1"), ServiceForms.changes(fields, smb2510, draft).keys)
    }

    @Test fun otherServicesKeepAllFields() {
        listOf(ServiceKind.SSH, ServiceKind.NFS, ServiceKind.UPS, ServiceKind.SNMP, ServiceKind.FTP).forEach { k ->
            assertEquals(k.name, ServiceForms.fields(k), ServiceForms.fields(k, JsonObject(emptyMap())))
        }
    }

    // --- auth.login_ex: new `DENIED` response (27, auth.py: AuthRespDenied) ---

    @Test fun deniedSignInExplainsMissingAccess() {
        val e = WebSocketAuth.failure(obj("""{"response_type": "DENIED"}"""))
        assertTrue(e is TrueNasException.AuthFailed)
        assertEquals(API_ACCESS_DENIED_MESSAGE, e.message)
        assertTrue(e.message!!.contains("web UI access"))
        assertTrue(WebSocketAuth.failure(obj("""{"response_type": "AUTH_ERR"}""")) is TrueNasException.PasswordRejected)
    }

    @Test fun apiKeyLoginHandlesDenied() {
        val src = File("src/main/java/app/truenascompanion/data/api/WebSocketTrueNasApi.kt").readText()
        assertTrue(src.contains("\"DENIED\" -> throw TrueNasException.AuthFailed(API_ACCESS_DENIED_MESSAGE)"))
    }

    @Test fun appDeleteDoesNotSendRemovedOption() {
        // `force_remove_ix_volumes` was removed from app.delete in 27; YTN only sends remove_images / remove_ix_volumes.
        val src = File("src/main/java/app/truenascompanion").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertFalse(src.contains("force_remove_ix_volumes"))
    }

    @Test fun bulkUpgradeJobHasATitle() {
        assertEquals("Upgrade apps", JobInfo(1, "app.upgrade_bulk", null, null, JobState.RUNNING, null, null, null, false, null, null).title())
    }

    // --- Remember last screen / refresh on return ---

    @Test fun launchPolicyTruthTable() {
        val soon = 5_000L; val later = 30_000L
        // No saved state: nothing to restore (fresh launch from the launcher).
        assertFalse(LaunchPolicy.restoreSavedState(false, true, null, rememberLastScreen = true))
        assertFalse(LaunchPolicy.restoreSavedState(false, false, null, rememberLastScreen = false))
        // The app was closed (new process): Home by default, the last screen when the setting is on.
        assertFalse(LaunchPolicy.restoreSavedState(true, true, later, rememberLastScreen = false))
        assertTrue(LaunchPolicy.restoreSavedState(true, true, later, rememberLastScreen = true))
        // Rotation / configuration change while on screen (same process, never in the background): keep the screen.
        assertTrue(LaunchPolicy.restoreSavedState(true, false, null, rememberLastScreen = false))
        assertTrue(LaunchPolicy.restoreSavedState(true, false, null, rememberLastScreen = true))
        // A screen Android rebuilds right after the app left the foreground keeps its place.
        assertTrue(LaunchPolicy.restoreSavedState(true, false, soon, rememberLastScreen = false))
    }

    /** 1.13.1 regression: the process outlived the screen (a running service keeps it alive), so it isn't "first". */
    @Test fun reopenAfterAWhileWithTheProcessStillAliveLandsOnHome() {
        for (away in listOf(30_000L, 60_000L, 3_600_000L, 86_400_000L)) {
            assertFalse("off, away $away ms", LaunchPolicy.restoreSavedState(true, false, away, rememberLastScreen = false))
            assertTrue("on, away $away ms", LaunchPolicy.restoreSavedState(true, false, away, rememberLastScreen = true))
        }
        assertTrue("under 30 s is still the same visit", LaunchPolicy.restoreSavedState(true, false, 29_999, rememberLastScreen = false))
    }

    @Test fun settingIsOnlyReadWhenItDecides() {
        assertTrue(LaunchPolicy.needsSetting(true, true, 1_000))
        assertTrue(LaunchPolicy.needsSetting(true, false, 120_000))
        assertFalse("rotation: restore without asking", LaunchPolicy.needsSetting(true, false, null))
        assertFalse("rebuilt right away: restore without asking", LaunchPolicy.needsSetting(true, false, 2_000))
        assertFalse("no saved state: nothing to decide", LaunchPolicy.needsSetting(false, true, 120_000))
    }

    @Test fun trackerReportsHowLongTheAppWasAway() {
        val t = ReturnRefreshTracker()
        assertNull("never in the background", t.awayMs(5_000))
        t.onBackground(10_000)
        assertEquals(45_000L, t.awayMs(55_000))
        t.onForeground(55_000)
        assertNull("back on screen", t.awayMs(60_000))
    }

    @Test fun returnRefreshAfterThirtySeconds() {
        val t = ReturnRefreshTracker()
        assertFalse("first start is not a return", t.onForeground(1_000))
        t.onBackground(10_000)
        assertFalse("29.9 s away", t.onForeground(39_900))
        assertEquals(0L, t.returns.value)
        t.onBackground(50_000)
        assertTrue("30 s away", t.onForeground(80_000))
        assertEquals(1L, t.returns.value)
        assertFalse("one return, one refresh", t.onForeground(200_000))
        t.onBackground(300_000)
        assertTrue("an hour away", t.onForeground(300_000 + 3_600_000))
        assertEquals(2L, t.returns.value)
        assertEquals(30_000L, ReturnRefreshTracker.THRESHOLD_MS)
        assertFalse(ReturnRefreshTracker.shouldRefresh(null, 1_000_000))
    }

    // --- Warm return: coming back to a screen Android kept alive (1.13.2) ---

    @Test fun warmReturnUnderThirtySecondsStays() {
        for (away in listOf(0L, 5_000L, 29_999L)) {
            for (remember in listOf(false, true)) {
                assertEquals("away $away, remember $remember", WarmReturn.STAY, LaunchPolicy.warmReturn(away, remember, deepLink = false))
            }
        }
        assertEquals("rotation or not away at all", WarmReturn.STAY, LaunchPolicy.warmReturn(null, rememberLastScreen = false, deepLink = false))
    }

    @Test fun warmReturnBetweenThirtySecondsAndFiveMinutesRefreshesInPlace() {
        for (away in listOf(30_000L, 60_000L, 299_999L)) {
            assertEquals("away $away", WarmReturn.REFRESH, LaunchPolicy.warmReturn(away, rememberLastScreen = false, deepLink = false))
            assertEquals("away $away", WarmReturn.REFRESH, LaunchPolicy.warmReturn(away, rememberLastScreen = true, deepLink = false))
        }
    }

    /** The reported case: back after ~2 hours on the Update screen, setting off. */
    @Test fun warmReturnAfterFiveMinutesOpensHomeUnlessRemembering() {
        assertEquals(5 * 60_000L, ReturnRefreshTracker.HOME_RESET_THRESHOLD_MS)
        for (away in listOf(300_000L, 2 * 3_600_000L, 3 * 86_400_000L)) {
            assertEquals("off, away $away", WarmReturn.HOME, LaunchPolicy.warmReturn(away, rememberLastScreen = false, deepLink = false))
            assertEquals("on, away $away", WarmReturn.REFRESH, LaunchPolicy.warmReturn(away, rememberLastScreen = true, deepLink = false))
        }
    }

    @Test fun warmReturnLetsADeepLinkWin() {
        assertEquals(WarmReturn.REFRESH, LaunchPolicy.warmReturn(2 * 3_600_000L, rememberLastScreen = false, deepLink = true))
        assertEquals(WarmReturn.REFRESH, LaunchPolicy.warmReturn(2 * 3_600_000L, rememberLastScreen = true, deepLink = true))
        assertTrue(HomeResetDecision.goHome(rememberLastScreen = false, deepLinkNoted = false, deepLinkPending = false))
        assertFalse("setting on", HomeResetDecision.goHome(true, false, false))
        assertFalse("deep link delivered", HomeResetDecision.goHome(false, true, false))
        assertFalse("deep link pending", HomeResetDecision.goHome(false, false, true))
    }

    @Test fun homeResetRequestsAreCancelledByDeepLinks() {
        HomeReset.dropPending(); HomeReset.takeDeepLinkNote()
        HomeReset.request()
        val r = HomeReset.request.value
        assertTrue(r != null)
        HomeReset.noteDeepLink() // deep link after onStart: cancels the request
        assertNull(HomeReset.request.value)
        HomeReset.request() // deep link before the decision finished: no new request
        assertNull(HomeReset.request.value)
        assertTrue(HomeReset.takeDeepLinkNote())
        assertFalse("note is cleared once taken", HomeReset.takeDeepLinkNote())
        HomeReset.request()
        val again = HomeReset.request.value!!
        assertTrue(again.id != r!!.id)
        HomeReset.clear(r)
        assertEquals("clearing an old request keeps the new one", again, HomeReset.request.value)
        HomeReset.dropPending()
        assertNull(HomeReset.request.value)
    }

    @Test fun warmReturnWiring() {
        val main = File("src/main/java/app/truenascompanion/MainActivity.kt").readText()
        assertTrue("away time read before onForeground clears it", main.indexOf("ReturnRefresh.tracker.awayMs(now)") in 0 until main.indexOf("ReturnRefresh.tracker.onForeground(now)"))
        assertTrue(main.contains("LaunchPolicy.warmReturn(away, remember, deepLink)"))
        assertTrue(main.contains("HomeReset.noteDeepLink()"))
        assertTrue("elapsedRealtime keeps counting in deep sleep", main.contains("SystemClock.elapsedRealtime()"))
        assertFalse(main.contains("uptimeMillis()"))
        val root = File("src/main/java/app/truenascompanion/ui/AppRoot.kt").readText()
        assertTrue("fresh navigation state starts on Home", root.contains("key(homeResets) { rememberNavController() }"))
    }

    @Test fun mainActivityWiring() {
        val src = File("src/main/java/app/truenascompanion/MainActivity.kt").readText()
        assertTrue(src.contains("super.onCreate(if (restore) savedInstanceState else null)"))
        // 1.13.1: the decision uses how long the app was away, not only whether the process is new.
        assertTrue(src.contains("ReturnRefresh.tracker.awayMs("))
        assertTrue(src.contains("LaunchPolicy.needsSetting("))
        // An old intent is never replayed when the saved state was dropped.
        assertTrue(src.contains("if (savedInstanceState == null) handleIntent(intent)"))
        assertTrue(src.contains("ReturnRefresh.tracker.onForeground("))
        assertTrue("rotation isn't a trip to the background", Regex("""if \(!isChangingConfigurations\) \{\s+c\.appLock\.onBackground\(\)\s+ReturnRefresh\.tracker\.onBackground""").containsMatchIn(src))
        // Every pull-to-refresh screen goes through the wrapper that also reloads on return.
        val ui = File("src/main/java/app/truenascompanion/ui").walkTopDown().filter { it.extension == "kt" && it.name != "PullRefreshBox.kt" }
        ui.forEach { f -> assertFalse(f.path, f.readText().contains("PullToRefreshBox(")) }
    }

    @Test fun rememberLastScreenIsOffByDefaultAndExported() {
        val store = File("src/main/java/app/truenascompanion/data/store/SettingsStore.kt").readText()
        assertTrue(store.contains("it[Keys.REMEMBER_LAST_SCREEN] ?: false"))
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val g = json.decodeFromString<GlobalExport>(json.encodeToString(GlobalExport(rememberLastScreen = true)))
        assertEquals(true, g.rememberLastScreen)
        assertNull("older exports don't have it", json.decodeFromString<GlobalExport>("""{"theme": "DARK"}""").rememberLastScreen)
    }
}
