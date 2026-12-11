package app.truenascompanion

import app.truenascompanion.wear.WatchSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Watch messages are only read when the sender advertises the YTN watch capability. */
class WatchSourceTest {
    @Test fun acceptsOnlyNodesWithTheWatchCapability() {
        assertTrue(WatchSource.accepts("watch-1", setOf("watch-1", "watch-2")))
        assertFalse(WatchSource.accepts("tablet-9", setOf("watch-1")))
        assertFalse(WatchSource.accepts("watch-1", emptySet()))
        assertFalse(WatchSource.accepts("watch-1", null)) // Play services didn't answer
        assertFalse(WatchSource.accepts(null, setOf("watch-1")))
        assertFalse(WatchSource.accepts("", setOf("")))
    }

    @Test fun theServiceChecksTheSenderBeforeHandlingAnything() {
        val f = File("src/full/java/app/truenascompanion/wear/WearMessageService.kt").takeIf { it.exists() }
            ?: File("app/src/full/java/app/truenascompanion/wear/WearMessageService.kt")
        val src = f.readText()
        val receive = src.substringAfter("override fun onMessageReceived(event: MessageEvent) {").substringBefore("\n    }\n")
        assertTrue(receive, receive.contains("WatchSource.accepts(event.sourceNodeId, watchNodeIds())"))
        assertTrue(receive, receive.indexOf("return") < receive.indexOf("handle(event)"))
        assertTrue(src.contains("WearLink.CAPABILITY_WATCH"))
        // Power requests still only post the in-app confirmation.
        val power = src.substringAfter("WearLink.MSG_POWER ->")
        assertFalse(power, power.contains("system.reboot") || power.contains("system.shutdown"))
        assertTrue(power.contains("postAutomationPrompt"))
    }
}
