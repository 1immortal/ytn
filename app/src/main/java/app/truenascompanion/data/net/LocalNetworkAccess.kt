package app.truenascompanion.data.net

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.truenascompanion.data.model.ServerConfig

/**
 * Issue #22: Android 17 (API 37) "local network protection". Apps targeting 37 can't open TCP/UDP connections to
 * LAN addresses until the user grants [PERMISSION] (part of the Nearby devices group). Denied TCP connects are
 * silently dropped, so OkHttp reports a plain "connection timed out".
 * https://developer.android.com/privacy-and-security/local-network-permission
 */
object LocalNetworkAccess {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    private const val API_ENFORCED = 37

    /** Updated on every app start/resume; read by error messages that have no Context. */
    @Volatile var missing: Boolean = false
        internal set

    fun enforced(sdkInt: Int = Build.VERSION.SDK_INT) = sdkInt >= API_ENFORCED

    fun granted(context: Context): Boolean =
        !enforced() || context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun refresh(context: Context): Boolean { missing = !granted(context); return !missing }

    /** True if any address of [server] is (or may be) on the home network. */
    fun needsLan(server: ServerConfig): Boolean =
        listOfNotNull(server.url, server.localUrl).any { url -> LocalDetector.hostOf(url)?.let(::isLocalHost) == true }

    /**
     * Pure, unit tested. Private IPv4 (RFC 1918), link-local, IPv6 ULA/link-local, `.local`/`.lan`/`.home.arpa`
     * names and single-label names count as local. Tailscale's 100.64/10 range and public names don't.
     */
    fun isLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().removePrefix("[").removeSuffix("]").lowercase().substringBefore('%')
        if (host.isEmpty()) return false
        ipv4(host)?.let { (a, b) ->
            return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        if (host.contains(':')) return host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe8") ||
            host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb")
        if (host.endsWith(".ts.net")) return false
        return host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa") ||
            host.endsWith(".internal") || !host.contains('.')
    }

    private fun ipv4(host: String): Pair<Int, Int>? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val n = parts.map { it.toIntOrNull()?.takeIf { v -> v in 0..255 } ?: return null }
        return n[0] to n[1]
    }

    const val HINT = "Android 17 blocks YTN from your home network until you allow it: " +
        "Settings › Apps › YTN › Permissions › Nearby devices › Allow."
}
