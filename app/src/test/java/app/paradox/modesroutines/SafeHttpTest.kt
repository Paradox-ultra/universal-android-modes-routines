package app.paradox.modesroutines

import app.paradox.modesroutines.integrations.standard.*
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException

class SafeHttpTest {

    private fun ip(s: String) = InetAddress.getByName(s)
    private fun cls(s: String) = UrlPolicy.classify(ip(s))

    @Test fun ipv4Classification() {
        assertEquals(AddressClass.LOOPBACK, cls("127.0.0.1"))
        assertEquals(AddressClass.LOOPBACK, cls("127.255.0.9"))
        assertEquals(AddressClass.PRIVATE, cls("10.1.2.3"))
        assertEquals(AddressClass.PRIVATE, cls("172.16.0.1"))
        assertEquals(AddressClass.PRIVATE, cls("172.31.255.255"))
        assertEquals(AddressClass.PUBLIC, cls("172.32.0.1"))
        assertEquals(AddressClass.PRIVATE, cls("192.168.1.10"))
        assertEquals(AddressClass.LINK_LOCAL, cls("169.254.169.254")) // cloud metadata
        assertEquals(AddressClass.CGNAT, cls("100.64.0.1"))
        assertEquals(AddressClass.MULTICAST, cls("224.0.0.251"))
        assertEquals(AddressClass.UNSPECIFIED, cls("0.0.0.0"))
        assertEquals(AddressClass.RESERVED, cls("255.255.255.255"))
        assertEquals(AddressClass.RESERVED, cls("192.0.2.1"))
        assertEquals(AddressClass.PUBLIC, cls("8.8.8.8"))
    }

    @Test fun ipv6Classification() {
        assertEquals(AddressClass.LOOPBACK, cls("::1"))
        assertEquals(AddressClass.UNSPECIFIED, cls("::"))
        assertEquals(AddressClass.LINK_LOCAL, cls("fe80::1"))
        assertEquals(AddressClass.PRIVATE, cls("fd12:3456::1"))
        assertEquals(AddressClass.MULTICAST, cls("ff02::1"))
        assertEquals(AddressClass.LOOPBACK, cls("::ffff:127.0.0.1")) // IPv4-mapped
        assertEquals(AddressClass.LINK_LOCAL, cls("64:ff9b::a9fe:a9fe")) // NAT64 of 169.254.169.254
        assertEquals(AddressClass.RESERVED, cls("2001:db8::1"))
        assertEquals(AddressClass.PUBLIC, cls("2606:4700:4700::1111"))
    }

    private fun resolver(vararg map: Pair<String, String>) = HostResolver { h ->
        map.filter { it.first == h }.map { InetAddress.getByName(it.second) }.ifEmpty { throw UnknownHostException(h) }
    }

    @Test fun urlChecks() {
        val r = resolver("api.example.com" to "93.184.216.34", "hub.lan" to "192.168.1.20", "sneaky.example" to "127.0.0.1",
            "mixed.example" to "93.184.216.34", "mixed.example" to "10.0.0.5")
        assertTrue(UrlPolicy.check("https://api.example.com/x", false, r) is UrlCheck.Allowed)
        assertTrue(UrlPolicy.check("ftp://api.example.com", false, r) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("javascript:alert(1)", false, r) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("file:///etc/passwd", false, r) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("https://user:pw@api.example.com/", false, r) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("ht tp://bad url", false, r) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("https://nope.example/", false, r) is UrlCheck.Blocked) // unresolvable
        // Hostname that resolves to loopback: blocked even with local network allowed.
        assertTrue(UrlPolicy.check("https://sneaky.example/", true, r) is UrlCheck.Blocked)
        // Private LAN only with explicit opt-in.
        assertTrue(UrlPolicy.check("http://hub.lan:8123/api", false, r) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("http://hub.lan:8123/api", true, r) is UrlCheck.Allowed)
        // Any blocked address among several fails the check.
        assertTrue(UrlPolicy.check("https://mixed.example/", false, r) is UrlCheck.Blocked)
        // IP literals.
        assertTrue(UrlPolicy.check("http://169.254.169.254/latest/meta-data", true) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("http://[::1]:8080/", true) is UrlCheck.Blocked)
        assertTrue(UrlPolicy.check("http://[::ffff:7f00:1]/", true) is UrlCheck.Blocked)
    }

    @Test fun dnsChangeIsRevalidatedOnEveryRequest() {
        var calls = 0
        val rebinding = HostResolver { _ -> calls++; listOf(InetAddress.getByName(if (calls == 1) "93.184.216.34" else "127.0.0.1")) }
        assertTrue(UrlPolicy.check("https://rebind.example/", false, rebinding) is UrlCheck.Allowed)
        assertTrue(UrlPolicy.check("https://rebind.example/", false, rebinding) is UrlCheck.Blocked)
    }

    // ---- Redirect handling against a real local server. The test policy treats 127.0.0.1/"localhost" as
    // allowed (so we can talk to the test server) and resolves "metadata.test" to 169.254.169.254.

    private lateinit var server: HttpServer
    private var port = 0
    @Volatile private var lastAuthAtB: String? = "unset"

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        port = server.address.port
        fun redirect(path: String, to: String) = server.createContext(path) { ex ->
            ex.responseHeaders.add("Location", to); ex.sendResponseHeaders(302, -1); ex.close()
        }
        redirect("/to-metadata", "http://metadata.test/latest")
        redirect("/loop", "/loop")
        server.createContext("/307") { ex -> ex.responseHeaders.add("Location", "http://localhost:$port/b"); ex.sendResponseHeaders(307, -1); ex.close() }
        server.createContext("/drip") { ex ->
            ex.sendResponseHeaders(200, 0)
            runCatching { ex.responseBody.use { o -> repeat(40) { o.write(97); o.flush(); Thread.sleep(100) } } }
        }
        redirect("/to-other-host", "http://localhost:$port/b")
        server.createContext("/b") { ex ->
            lastAuthAtB = ex.requestHeaders.getFirst("Authorization")
            val body = "ok".toByteArray(); ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
        }
        server.createContext("/big") { ex ->
            val body = ByteArray(10_000) { 'a'.code.toByte() }; ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After fun stop() = server.stop(0)

    private val testResolver = HostResolver { h ->
        when (h) {
            "127.0.0.1", "localhost" -> listOf(InetAddress.getByName("127.0.0.1"))
            "metadata.test" -> listOf(InetAddress.getByName("169.254.169.254"))
            else -> throw UnknownHostException(h)
        }
    }
    private val testPolicy: (String, Boolean, HostResolver) -> UrlCheck = { url, allowLocal, res ->
        val host = java.net.URI(url).host
        if (host == "127.0.0.1" || host == "localhost") UrlCheck.Allowed(java.net.URI(url), res.resolve(host))
        else UrlPolicy.check(url, allowLocal, res)
    }
    private val client get() = SafeHttpClient(testResolver, testPolicy)
    private fun get(path: String, headers: Map<String, String> = emptyMap()) =
        client.execute(HttpRequestSpec("GET", "http://127.0.0.1:$port$path", headers, null, 5_000, false))

    @Test fun redirectToBlockedDestinationIsRejected() {
        val r = get("/to-metadata")
        assertTrue(r is HttpOutcome.Blocked)
        assertTrue((r as HttpOutcome.Blocked).reason.startsWith("Redirect blocked"))
    }

    @Test fun redirectLoopStops() {
        val r = get("/loop")
        assertEquals(HttpOutcome.Blocked("Too many redirects"), r)
    }

    @Test fun headersAreNotForwardedToAnotherHost() {
        val r = get("/to-other-host", mapOf("Authorization" to "Bearer secret-token"))
        assertTrue(r is HttpOutcome.Response && r.code == 200 && r.redirects == 1)
        assertNull(lastAuthAtB)
    }

    @Test fun postBodyIsNotForwardedToAnotherHost() {
        val r = client.execute(HttpRequestSpec("POST", "http://127.0.0.1:$port/307", emptyMap(), "secret", 5_000, false))
        assertTrue(r.toString(), r is HttpOutcome.Blocked)
        assertEquals("unset", lastAuthAtB) // /b was never reached
    }

    @Test fun slowResponseCannotOutlastTheTotalTimeout() {
        val start = System.currentTimeMillis()
        val r = client.execute(HttpRequestSpec("GET", "http://127.0.0.1:$port/drip", emptyMap(), null, 800, false))
        assertTrue(r.toString(), r is HttpOutcome.NetworkError)
        assertTrue(System.currentTimeMillis() - start < 2_500)
    }

    @Test fun responseBodyIsCapped() {
        val r = get("/big") as HttpOutcome.Response
        assertEquals(4096, r.body.length)
    }
}
