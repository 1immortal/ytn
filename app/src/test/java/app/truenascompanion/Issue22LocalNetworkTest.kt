package app.truenascompanion

import app.truenascompanion.data.api.TrueNasException
import app.truenascompanion.data.api.mapNetworkError
import app.truenascompanion.data.model.ServerConfig
import app.truenascompanion.data.net.LocalNetworkAccess
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class Issue22LocalNetworkTest {
    @After fun reset() { LocalNetworkAccess.missing = false }

    @Test fun enforcedFromApi37() {
        assertFalse(LocalNetworkAccess.enforced(36))
        assertTrue(LocalNetworkAccess.enforced(37))
    }

    @Test fun localHosts() {
        listOf("192.168.1.10", "10.0.0.5", "172.16.0.1", "172.31.255.1", "169.254.3.4", "[fd00::1]", "fe80::1%wlan0",
            "nas.local", "truenas.lan", "nas.home.arpa", "truenas").forEach { assertTrue(it, LocalNetworkAccess.isLocalHost(it)) }
        listOf("8.8.8.8", "172.32.0.1", "100.101.102.103", "nas.tail1234.ts.net", "nas.example.com", "2001:db8::1", "")
            .forEach { assertFalse(it, LocalNetworkAccess.isLocalHost(it)) }
    }

    @Test fun needsLanLooksAtBothAddresses() {
        assertTrue(LocalNetworkAccess.needsLan(ServerConfig(id = "a", name = "a", url = "https://192.168.1.10")))
        assertTrue(LocalNetworkAccess.needsLan(ServerConfig(id = "a", name = "a", url = "https://nas.example.com", localUrl = "https://10.0.0.2:8443")))
        assertFalse(LocalNetworkAccess.needsLan(ServerConfig(id = "a", name = "a", url = "https://nas.example.com")))
    }

    @Test fun timeoutExplainsThePermissionOnlyWhenMissing() {
        assertEquals("Connection timed out.", mapNetworkError(SocketTimeoutException("connect timed out")) { null }.message)
        LocalNetworkAccess.missing = true
        val e = mapNetworkError(SocketTimeoutException("connect timed out")) { null }
        assertTrue(e is TrueNasException.Timeout)
        assertTrue(e.message!!.contains("Nearby devices"))
    }
}
