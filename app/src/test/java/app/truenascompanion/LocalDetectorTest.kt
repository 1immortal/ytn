package app.truenascompanion

import app.truenascompanion.TestTls.https
import app.truenascompanion.data.net.LocalDetector
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Port detection accepts any certificate, so it must never carry credentials and must never be redirected to another
 * machine (scheme, host and port have to stay the same).
 */
class LocalDetectorTest {
    private val nas = MockWebServer().https()
    private val other = MockWebServer().https()
    private val nasRequests = CopyOnWriteArrayList<RecordedRequest>()
    private val otherRequests = CopyOnWriteArrayList<RecordedRequest>()

    @Before fun start() {
        nas.start(); other.start()
        other.dispatcher = record(otherRequests) { MockResponse().setBody("""["v25.10.0"]""") }
    }

    @After fun stop() {
        runCatching { nas.shutdown() }; runCatching { other.shutdown() }
    }

    private fun record(into: MutableList<RecordedRequest>, answer: (RecordedRequest) -> MockResponse) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse = answer(request).also { into += request }
    }

    private fun detect() = runBlocking {
        LocalDetector.detect("127.0.0.1", candidates = listOf(LocalDetector.Candidate("https", nas.port)))
    }

    @Test fun sameOriginNeedsSchemeHostAndPort() {
        val from = "https://192.168.1.10:444/".toHttpUrl()
        assertTrue(LocalDetector.sameOrigin(from, "https://192.168.1.10:444/ui/".toHttpUrl()))
        assertTrue(LocalDetector.sameOrigin("https://NAS.lan/".toHttpUrl(), "https://nas.lan/ui/".toHttpUrl()))
        assertFalse(LocalDetector.sameOrigin(from, "https://192.168.1.11:444/".toHttpUrl()))
        assertFalse(LocalDetector.sameOrigin(from, "https://192.168.1.10:443/".toHttpUrl()))
        assertFalse(LocalDetector.sameOrigin(from, "http://192.168.1.10:444/".toHttpUrl()))
    }

    @Test fun findsTheNasWithoutSendingAnyCredentials() {
        nas.dispatcher = record(nasRequests) { r ->
            if (r.path == "/api/versions") MockResponse().setBody("""["v25.04.2","v25.10.0"]""") else MockResponse().setResponseCode(404)
        }
        assertEquals("https://127.0.0.1:${nas.port}", detect()?.url)
        assertTrue(nasRequests.isNotEmpty())
        nasRequests.forEach { r ->
            assertEquals("GET", r.method)
            assertNull(r.getHeader("Authorization"))
            assertNull(r.getHeader("Proxy-Authorization"))
            assertNull(r.getHeader("Cookie"))
            assertEquals(0L, r.bodySize)
            val url = r.requestUrl!!
            assertEquals("", url.username); assertEquals("", url.password)
            assertNull(url.query)
        }
    }

    @Test fun doesNotSendCookiesOrAnswerAuthChallenges() {
        nas.dispatcher = record(nasRequests) { r ->
            when (r.path) {
                "/api/versions" -> MockResponse().setResponseCode(401).addHeader("WWW-Authenticate", "Basic realm=\"nas\"").addHeader("Set-Cookie", "sid=abc; Path=/")
                else -> MockResponse().setResponseCode(401).addHeader("WWW-Authenticate", "Basic realm=\"nas\"")
            }
        }
        assertNull(detect())
        assertEquals(listOf("/api/versions", "/"), nasRequests.map { it.path })
        nasRequests.forEach { assertNull(it.getHeader("Cookie")); assertNull(it.getHeader("Authorization")) }
    }

    @Test fun followsARedirectOnTheSameOrigin() {
        nas.dispatcher = record(nasRequests) { r ->
            when (r.path) {
                "/" -> MockResponse().setResponseCode(302).addHeader("Location", "/ui/")
                "/ui/" -> MockResponse().setBody("<title>TrueNAS</title>")
                else -> MockResponse().setResponseCode(404)
            }
        }
        assertEquals("https://127.0.0.1:${nas.port}", detect()?.url)
        assertEquals(listOf("/api/versions", "/", "/ui/"), nasRequests.map { it.path })
    }

    @Test fun neverFollowsARedirectToAnotherMachine() {
        nas.dispatcher = record(nasRequests) { r ->
            MockResponse().setResponseCode(302).addHeader("Location", "https://localhost:${other.port}${r.path}")
        }
        assertNull(detect())
        assertEquals(0, otherRequests.size)
        assertEquals(listOf("/api/versions", "/"), nasRequests.map { it.path })
    }

    @Test fun stopsAfterAFewRedirects() {
        nas.dispatcher = record(nasRequests) { r -> MockResponse().setResponseCode(302).addHeader("Location", r.path + "x") }
        assertNull(detect())
        // Two probes, each the first request plus MAX_REDIRECTS follow-ups.
        assertEquals(2 * (LocalDetector.MAX_REDIRECTS + 1), nasRequests.size)
    }
}
