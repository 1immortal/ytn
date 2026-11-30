package app.truenascompanion

import app.truenascompanion.data.model.ServerConfig
import app.truenascompanion.util.LogSafe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException

/** The Preview build keeps info logging, so log lines must not name the server or its addresses. */
class LogSafeTest {
    private val server = ServerConfig(
        id = "3f6c2a9e-1b7d-4c55-9f1e-2a8b7c6d5e4f", name = "Basement Vault", url = "https://vault.home.example.org:8443",
        localUrl = "https://192.168.1.10", tailscaleUrl = "https://truenas.tail1234.ts.net",
    )

    private fun assertClean(s: String) {
        listOf("Basement", "Vault", "vault.home", "example.org", "192.168", "tail1234", "ts.net", "fd00", "fe80", "nas.lan", "1-AbC")
            .forEach { assertFalse("\"$it\" leaked into: $s", s.contains(it, ignoreCase = true)) }
    }

    @Test fun serverTagIsStableAndAnonymous() {
        val tag = LogSafe.server(server)
        assertTrue(tag, tag.matches(Regex("server-[0-9a-f]{6}")))
        assertEquals(tag, LogSafe.server(server.copy(name = "Renamed", url = "https://other.example.net")))
        assertFalse(tag == LogSafe.serverTag("another-id"))
        assertClean(tag)
    }

    @Test fun redactsUrlsHostsAndIps() {
        val samples = listOf(
            "Failed to connect to vault.home.example.org/192.168.1.10:8443",
            "Unable to resolve host \"nas.lan\": No address associated with hostname",
            "Unable to resolve host \"vaultbox\": No address associated with hostname",
            "Refused to send a request over cleartext http to vault.home.example.org",
            "GET https://vault.home.example.org:8443/api/current?x=1 failed",
            "connect to [fd00::10]:443 timed out",
            "route via fe80::1c2a:3bff:fe4d:5e6f%wlan0 failed",
            "peer 2001:db8:85a3::8a2e:370:7334 unreachable",
            "Basement Vault answered 502",
            "wss://truenas.tail1234.ts.net/websocket closed",
        )
        samples.forEach { assertClean(LogSafe.text(it, LogSafe.knownStrings(server))) }
        assertEquals("Failed to connect to <host>/<ip>", LogSafe.text("Failed to connect to vault.home.example.org/192.168.1.10:8443"))
        assertEquals("Unable to resolve host \"<host>\": No address associated with hostname",
            LogSafe.text("Unable to resolve host \"vaultbox\": No address associated with hostname"))
    }

    @Test fun redactsTokenLookingStrings() {
        val key = "1-AbCdEfGhIjKlMnOpQrStUvWxYz0123456789abcdefGHIJKLmnopqrstuvwx"
        val s = LogSafe.text("auth.login_with_api_key rejected $key")
        assertClean(s)
        assertTrue(s, s.contains(LogSafe.SECRET))
    }

    @Test fun keepsUsefulWordsAndTheExceptionClass() {
        assertEquals("SocketTimeoutException: timeout", LogSafe.error(java.net.SocketTimeoutException("timeout")))
        assertEquals("ConnectException: Connection refused", LogSafe.error(ConnectException("Connection refused")))
        assertEquals("IOException", LogSafe.error(IOException()))
        val e = LogSafe.error(UnknownHostException("Unable to resolve host \"vault.home.example.org\""), server)
        assertTrue(e, e.startsWith("UnknownHostException: Unable to resolve host"))
        assertClean(e)
        // A server name is only removed as a whole word: "on" must not break "connection".
        assertEquals("connection lost", LogSafe.text("connection lost", listOf("onn")))
    }

    @Test fun logLinesDontUseRawServerNamesOrMessages() {
        val root = File("src").takeIf { it.exists() } ?: File("app/src")
        val logCall = Regex("""Log\.[vdiwe]\(.*""")
        val offenders = root.walkTopDown().filter { it.isFile && it.extension == "kt" && "/test/" !in it.path && "/androidTest/" !in it.path }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, line ->
                val call = logCall.find(line)?.value ?: return@mapIndexedNotNull null
                if (Regex("""server\.(name|url|displayHost|localUrl|tailscaleUrl)|\.message\}|\$\{?e\.message""").containsMatchIn(call)) "${f.path}:${i + 1}" else null
            } }.toList()
        assertTrue("Log lines with raw server names or messages: $offenders", offenders.isEmpty())
    }
}
