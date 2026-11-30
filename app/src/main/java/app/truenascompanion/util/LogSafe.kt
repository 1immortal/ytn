package app.truenascompanion.util

import app.truenascompanion.data.model.ServerConfig
import java.security.MessageDigest

/**
 * Text for logcat. Release builds drop info/debug logging, but the Preview build keeps it, so nothing that names your
 * server goes in: servers are logged as a short stable tag, and error messages lose server names, addresses (URLs,
 * hostnames, IPv4/IPv6) and anything that looks like a key or token.
 */
object LogSafe {
    const val HOST = "<host>"
    const val IP = "<ip>"
    const val URL = "<url>"
    const val SECRET = "<redacted>"
    const val SERVER = "<server>"

    /** "server-1a2b3c": stable per server, says nothing about its name or address. */
    fun server(s: ServerConfig): String = serverTag(s.id)

    fun serverTag(id: String): String =
        "server-" + MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(3).joinToString("") { "%02x".format(it) }

    /** Exception class plus its redacted message (no stack trace: frames are fine, but nested messages aren't). */
    fun error(t: Throwable?, server: ServerConfig? = null): String {
        if (t == null) return "error"
        val known = server?.let { knownStrings(it) }.orEmpty()
        val msg = t.message?.let { text(it, known) }
        return if (msg.isNullOrBlank()) t.javaClass.simpleName else "${t.javaClass.simpleName}: $msg"
    }

    /** Server names and hosts that may show up literally in a message. */
    fun knownStrings(s: ServerConfig): List<String> =
        (listOf(s.name) + listOf(s.url, s.localUrl, s.tailscaleUrl).mapNotNull { it?.let(::hostOf) })
            .filter { it.length >= 3 }.distinct()

    private fun hostOf(url: String): String? {
        val h = url.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@')
        return when {
            h.startsWith("[") -> h.substringAfter('[').substringBefore(']')
            h.count { it == ':' } == 1 -> h.substringBefore(':')
            else -> h
        }.takeIf { it.isNotBlank() }
    }

    private val urlRe = Regex("""\b[a-zA-Z][a-zA-Z0-9+.-]*://[^\s"'<>]+""")
    private val ipv6Bracket = Regex("""\[[0-9a-fA-F:.%\w]*:[0-9a-fA-F:.%\w]*](:\d+)?""")
    private val ipv6 = Regex("""(?<![\w:.])(?:[0-9a-fA-F]{1,4}:){2,7}[0-9a-fA-F]{1,4}(?![\w:])|(?<![\w:.])[0-9a-fA-F]{0,4}(?::[0-9a-fA-F]{1,4})*::(?:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4})*)?(?![\w:])""")
    private val ipv4 = Regex("""(?<![\w.])(?:\d{1,3}\.){3}\d{1,3}(?::\d{1,5})?(?![\w.])""")
    private val hostname = Regex("""(?<![\w.-])(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+[a-zA-Z][a-zA-Z0-9-]{1,62}(?::\d{1,5})?(?![\w-])""")
    private val quotedHost = Regex("""(?i)\b(host|hostname)\s+"[^"]*"""")
    private val hostBeforeIp = Regex("""[\w.-]+/(?=<ip>)""")
    private val token = Regex("""(?<![\w-])[A-Za-z0-9_+/=-]{32,}(?![\w-])""")

    /** Redacts [message]; [known] are literal strings (server name, hosts) to remove first. */
    fun text(message: String, known: Collection<String> = emptyList()): String {
        var s = message
        known.sortedByDescending { it.length }.forEach { k ->
            s = Regex("(?<![\\w])" + Regex.escape(k) + "(?![\\w])", RegexOption.IGNORE_CASE).replace(s, SERVER)
        }
        s = urlRe.replace(s, URL)
        s = token.replace(s, SECRET)
        s = ipv6Bracket.replace(s, IP)
        s = ipv4.replace(s, IP)
        s = ipv6.replace(s, IP)
        s = quotedHost.replace(s) { "${it.groupValues[1]} \"$HOST\"" }
        s = hostBeforeIp.replace(s, "$HOST/")
        s = hostname.replace(s, HOST)
        return s
    }
}
