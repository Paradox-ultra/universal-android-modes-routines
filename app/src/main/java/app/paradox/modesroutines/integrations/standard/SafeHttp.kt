package app.paradox.modesroutines.integrations.standard

import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException

/** Classification of a destination address for SSRF protection. */
enum class AddressClass(val label: String) {
    PUBLIC("public"),
    PRIVATE("private network"),
    LOOPBACK("loopback"),
    LINK_LOCAL("link-local / cloud metadata"),
    CGNAT("carrier-grade NAT"),
    MULTICAST("multicast"),
    UNSPECIFIED("unspecified"),
    RESERVED("reserved / documentation"),
}

/** Result of validating a URL before connecting. */
sealed class UrlCheck {
    data class Allowed(val uri: URI, val addresses: List<InetAddress>) : UrlCheck()
    data class Blocked(val reason: String) : UrlCheck()
}

fun interface HostResolver {
    @Throws(UnknownHostException::class)
    fun resolve(host: String): List<InetAddress>

    companion object {
        val System = HostResolver { host -> InetAddress.getAllByName(host).toList() }
    }
}

/**
 * Destination policy for user-configured HTTP actions.
 * - Only http/https; no credentials in the URL.
 * - Every resolved address is classified; loopback, link-local (incl. 169.254.169.254 metadata),
 *   CGNAT, multicast, unspecified and reserved ranges are always blocked.
 * - Private LAN ranges (RFC 1918 / IPv6 ULA) are blocked unless the action explicitly allows the
 *   local network (legitimate use: home-automation webhooks).
 */
object UrlPolicy {

    fun classify(a: InetAddress): AddressClass {
        if (a is Inet6Address) {
            val b = a.address
            // IPv4-mapped (::ffff:a.b.c.d) and NAT64 (64:ff9b::/96) embed an IPv4 address.
            val mapped = b.sliceArray(0 until 10).all { it == 0.toByte() } && b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
            val nat64 = b[0] == 0x00.toByte() && b[1] == 0x64.toByte() && b[2] == 0xFF.toByte() && b[3] == 0x9B.toByte() &&
                b.sliceArray(4 until 12).all { it == 0.toByte() }
            if (mapped || nat64) return classify(InetAddress.getByAddress(b.sliceArray(12 until 16)))
            val first = b[0].toInt() and 0xFF
            val second = b[1].toInt() and 0xFF
            return when {
                a.isAnyLocalAddress -> AddressClass.UNSPECIFIED
                a.isLoopbackAddress -> AddressClass.LOOPBACK
                a.isLinkLocalAddress || (first == 0xFE && (second and 0xC0) == 0x80) -> AddressClass.LINK_LOCAL
                a.isMulticastAddress || first == 0xFF -> AddressClass.MULTICAST
                (first and 0xFE) == 0xFC -> AddressClass.PRIVATE // fc00::/7
                first == 0x20 && second == 0x01 && (b[2].toInt() and 0xFF) == 0x0D && (b[3].toInt() and 0xFF) == 0xB8 -> AddressClass.RESERVED // 2001:db8::/32
                b.all { it == 0.toByte() } -> AddressClass.UNSPECIFIED
                else -> AddressClass.PUBLIC
            }
        }
        val o = (a as Inet4Address).address.map { it.toInt() and 0xFF }
        return when {
            o[0] == 0 -> AddressClass.UNSPECIFIED
            o[0] == 127 -> AddressClass.LOOPBACK
            o[0] == 169 && o[1] == 254 -> AddressClass.LINK_LOCAL
            o[0] == 10 -> AddressClass.PRIVATE
            o[0] == 172 && o[1] in 16..31 -> AddressClass.PRIVATE
            o[0] == 192 && o[1] == 168 -> AddressClass.PRIVATE
            o[0] == 100 && o[1] in 64..127 -> AddressClass.CGNAT
            o[0] in 224..239 -> AddressClass.MULTICAST
            o[0] >= 240 -> AddressClass.RESERVED
            o[0] == 192 && o[1] == 0 && o[2] in setOf(0, 2) -> AddressClass.RESERVED
            o[0] == 198 && o[1] in 18..19 -> AddressClass.RESERVED
            o[0] == 198 && o[1] == 51 && o[2] == 100 -> AddressClass.RESERVED
            o[0] == 203 && o[1] == 0 && o[2] == 113 -> AddressClass.RESERVED
            else -> AddressClass.PUBLIC
        }
    }

    fun isAllowed(c: AddressClass, allowLocalNetwork: Boolean) =
        c == AddressClass.PUBLIC || (allowLocalNetwork && c == AddressClass.PRIVATE)

    fun check(url: String, allowLocalNetwork: Boolean, resolver: HostResolver = HostResolver.System): UrlCheck {
        val uri = try { URI(url.trim()) } catch (e: Exception) { return UrlCheck.Blocked("Malformed URL") }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return UrlCheck.Blocked("Only http and https URLs are allowed")
        if (!uri.rawUserInfo.isNullOrEmpty()) return UrlCheck.Blocked("Credentials in the URL are not allowed; use a header with a secret")
        val host = uri.host?.removePrefix("[")?.removeSuffix("]")
        if (host.isNullOrBlank()) return UrlCheck.Blocked("URL has no valid host")
        if (uri.port != -1 && uri.port !in 1..65535) return UrlCheck.Blocked("Invalid port")
        val addresses = try { resolver.resolve(host) } catch (e: UnknownHostException) {
            return UrlCheck.Blocked("Could not resolve host \"$host\"")
        }
        if (addresses.isEmpty()) return UrlCheck.Blocked("Host \"$host\" has no addresses")
        for (a in addresses) {
            val c = classify(a)
            if (!isAllowed(c, allowLocalNetwork)) {
                val hint = if (c == AddressClass.PRIVATE) " (enable \"Allow local network\" on this action if this is your own device)" else ""
                return UrlCheck.Blocked("Destination ${a.hostAddress} is a ${c.label} address and is blocked$hint")
            }
        }
        return UrlCheck.Allowed(uri, addresses)
    }
}

data class HttpRequestSpec(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
    val timeoutMillis: Long,
    val allowLocalNetwork: Boolean,
)

sealed class HttpOutcome {
    data class Response(val code: Int, val body: String, val finalUrl: String, val redirects: Int) : HttpOutcome()
    data class Blocked(val reason: String) : HttpOutcome()
    data class NetworkError(val reason: String) : HttpOutcome()
}

/**
 * Minimal HTTP client with SSRF protections. Redirects are followed manually (max [maxRedirects]) and
 * every hop is re-validated. Responses are capped at [maxBody] bytes and headers at [maxHeaderBytes].
 *
 * Residual risk (documented): HttpURLConnection resolves the host again when connecting. Validation
 * happens immediately before connecting and Android caches DNS briefly, which narrows but does not
 * fully eliminate a DNS-rebinding window.
 */
class SafeHttpClient(
    private val resolver: HostResolver = HostResolver.System,
    private val policy: (String, Boolean, HostResolver) -> UrlCheck = UrlPolicy::check,
    private val maxRedirects: Int = 3,
    private val maxBody: Int = 4096,
    private val maxHeaderBytes: Int = 16 * 1024,
) {
    fun execute(req: HttpRequestSpec): HttpOutcome {
        val deadline = System.currentTimeMillis() + req.timeoutMillis
        var url = req.url
        var method = req.method
        var body = req.body
        var redirects = 0
        while (true) {
            when (val c = policy(url, req.allowLocalNetwork, resolver)) {
                is UrlCheck.Blocked -> return HttpOutcome.Blocked(if (redirects > 0) "Redirect blocked: ${c.reason}" else c.reason)
                is UrlCheck.Allowed -> Unit
            }
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return HttpOutcome.NetworkError("Request timed out")
            var conn: HttpURLConnection? = null
            try {
                conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = remaining.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    readTimeout = remaining.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    instanceFollowRedirects = false
                    useCaches = false
                    // Headers may carry secrets: never forward them to a different host after a redirect.
                    val sameHost = URI(url).host.equals(URI(req.url).host, ignoreCase = true)
                    if (sameHost) req.headers.forEach { (k, v) -> setRequestProperty(k, v) }
                    if (method == "POST") {
                        doOutput = true
                        if (req.headers.keys.none { it.equals("Content-Type", true) }) setRequestProperty("Content-Type", "application/json")
                        outputStream.use { it.write((body ?: "").toByteArray()) }
                    }
                }
                val code = conn.responseCode
                val headerBytes = conn.headerFields.entries.sumOf { (k, v) -> (k?.length ?: 0) + v.sumOf { it.length } }
                if (headerBytes > maxHeaderBytes) return HttpOutcome.NetworkError("Response headers too large")
                if (code in 300..399 && code != 304) {
                    val location = conn.getHeaderField("Location") ?: return HttpOutcome.Response(code, "", url, redirects)
                    if (++redirects > maxRedirects) return HttpOutcome.Blocked("Too many redirects")
                    val next = runCatching { URI(url).resolve(location).toString() }.getOrNull()
                        ?: return HttpOutcome.Blocked("Redirect to a malformed URL")
                    if (url.startsWith("https://", true) && next.startsWith("http://", true)) {
                        return HttpOutcome.Blocked("Redirect from https to plain http was blocked")
                    }
                    url = next
                    if (code == 303 || ((code == 301 || code == 302) && method == "POST")) { method = "GET"; body = null }
                    // 307/308 repeat the POST: the body may hold secrets, so it never goes to a different host.
                    if (method == "POST" && !URI(next).host.equals(URI(req.url).host, ignoreCase = true)) {
                        return HttpOutcome.Blocked("Redirect would send the request body to a different host")
                    }
                    continue
                }
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                val text = stream?.use { s ->
                    val buf = ByteArray(maxBody); var n = 0
                    while (n < maxBody) {
                        if (System.currentTimeMillis() > deadline) return HttpOutcome.NetworkError("Request timed out")
                        val r = s.read(buf, n, maxBody - n); if (r < 0) break; n += r }
                    String(buf, 0, n, Charsets.UTF_8)
                } ?: ""
                return HttpOutcome.Response(code, text, url, redirects)
            } catch (e: UnknownHostException) {
                return HttpOutcome.NetworkError("No internet or unknown host")
            } catch (e: SocketTimeoutException) {
                return HttpOutcome.NetworkError("Request timed out")
            } catch (e: IOException) {
                return HttpOutcome.NetworkError("Network error: ${e.javaClass.simpleName}")
            } catch (e: IllegalArgumentException) {
                return HttpOutcome.Blocked("Malformed URL")
            } finally {
                conn?.disconnect()
            }
        }
    }
}
