package com.victorious.browser.linkcheck

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/** Redirect tracing against a real local HTTP server (plain sockets) with the real transport. */
class RedirectTracerTest {
    private lateinit var server: ServerSocket
    private lateinit var base: String
    private val seen = CopyOnWriteArrayList<String>()
    @Volatile private var running = true

    private fun reply(out: java.io.OutputStream, method: String, code: Int, headers: Map<String, String> = emptyMap(), body: String = "") {
        val bytes = body.toByteArray()
        val sb = StringBuilder("HTTP/1.1 $code X\r\n")
        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("Content-Length: ").append(bytes.size).append("\r\nConnection: close\r\n\r\n")
        out.write(sb.toString().toByteArray())
        if (method != "HEAD") out.write(bytes)
        out.flush()
    }

    private fun handle(method: String, path: String, cookie: String?, out: java.io.OutputStream) {
        seen += method + " " + path + " cookie=" + (cookie ?: "none")
        fun redirect(code: Int, loc: String) = reply(out, method, code, mapOf("Location" to loc))
        when (path.substringBefore('?')) {
            "/short" -> redirect(301, "/hop2")
            "/hop2" -> redirect(302, "$base/final?x=1")
            "/final" -> reply(out, method, 200, mapOf("Content-Type" to "text/plain", "X-Frame-Options" to "DENY"), "done")
            "/nohead" -> if (method == "HEAD") reply(out, method, 405) else redirect(302, "/final")
            "/meta" -> reply(out, method, 200, mapOf("Content-Type" to "text/html"),
                "<html><head><meta http-equiv=\"refresh\" content=\"0; url=/final\"></head><body>bye</body></html>")
            "/loopA" -> redirect(302, "/loopB")
            "/loopB" -> redirect(302, "/loopA")
            "/js" -> redirect(302, "javascript:alert(1)")
            else -> {
                val m = Regex("/chain/(\\d+)").find(path)
                if (m != null) redirect(302, "/chain/" + (m.groupValues[1].toInt() + 1)) else reply(out, method, 404)
            }
        }
    }

    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        base = "http://127.0.0.1:" + server.localPort
        Thread {
            while (running) {
                val s = try { server.accept() } catch (_: IOException) { break }
                Thread {
                    s.use { sock ->
                        try {
                            val rd = sock.getInputStream().bufferedReader()
                            val line = rd.readLine() ?: return@use
                            val parts = line.split(' ')
                            var cookie: String? = null
                            while (true) {
                                val h = rd.readLine() ?: break
                                if (h.isEmpty()) break
                                if (h.startsWith("Cookie:", true)) cookie = h.substringAfter(':').trim()
                            }
                            handle(parts[0], parts[1], cookie, sock.getOutputStream())
                        } catch (_: IOException) {
                        }
                    }
                }.start()
            }
        }.start()
    }

    @After fun stop() {
        running = false
        server.close()
    }

    private fun tracer(maxHops: Int = 10) = RedirectTracer(UrlConnectionHopTransport(), RedirectTracer.Limits(maxHops = maxHops))

    @Test fun followsFullChainWithHead() {
        val t = tracer().trace("$base/short")
        assertNull(t.stopReason)
        assertEquals(3, t.hops.size)
        assertEquals(2, t.redirectCount)
        assertEquals("$base/final?x=1", t.finalUrl)
        assertEquals(200, t.finalStatus)
        assertEquals(listOf(301, 302, 200), t.hops.map { it.status })
        assertEquals("DENY", t.header("x-frame-options"))
        assertTrue(t.hops.all { it.method == "HEAD" })
        assertTrue("no cookies sent", seen.all { it.endsWith("cookie=none") })
    }

    @Test fun fallsBackToGetWhenHeadRefused() {
        val t = tracer().trace("$base/nohead")
        assertEquals("GET", t.hops.first().method)
        assertEquals("$base/final", t.finalUrl)
    }

    @Test fun followsMetaRefresh() {
        val t = tracer().trace("$base/meta")
        assertEquals("meta", t.hops.first().via)
        assertEquals("$base/final", t.finalUrl)
    }

    @Test fun detectsLoop() {
        val t = tracer().trace("$base/loopA")
        assertNotNull(t.stopReason)
        assertTrue(t.stopReason!!.contains("loop"))
    }

    @Test fun capsHops() {
        val t = tracer(maxHops = 3).trace("$base/chain/0")
        assertTrue(t.stopReason!!.contains("more than 3"))
        assertEquals(4, t.redirectCount)
    }

    @Test fun refusesNonWebRedirect() {
        val t = tracer().trace("$base/js")
        assertTrue(t.stopReason!!.contains("non-web"))
    }

    @Test fun reportsConnectionFailure() {
        val dead = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = dead.localPort
        dead.close()
        val t = tracer().trace("http://127.0.0.1:$port/")
        assertTrue(t.stopReason!!.contains("could not connect"))
    }

    @Test fun publicLinkIntoPrivateAddressIsRefused() {
        val fake = object : HopTransport {
            override fun request(url: String, method: String, headers: Map<String, String>, maxBodyBytes: Int): HopResponse = when {
                url.startsWith("https://short.example") -> HopResponse(302, mapOf("Location" to listOf("http://192.168.1.1/admin")))
                else -> throw IOException("should not be contacted: $url")
            }
        }
        val t = RedirectTracer(fake).trace("https://short.example/x")
        assertTrue(t.stopReason!!.contains("private"))
        assertEquals(1, t.redirectCount)
    }

    @Test fun deadlineStopsTrace() {
        var now = 0L
        val fake = object : HopTransport {
            override fun request(url: String, method: String, headers: Map<String, String>, maxBodyBytes: Int): HopResponse {
                now += 15_000
                return HopResponse(302, mapOf("Location" to listOf(url + "x")))
            }
        }
        val t = RedirectTracer(fake, RedirectTracer.Limits(totalTimeoutMs = 20_000), clock = { now }).trace("https://a.example/")
        assertTrue(t.stopReason!!.contains("too long"))
    }

    @Test fun helpers() {
        assertEquals("https://x.example/", RedirectTracer.parseRefresh("0; URL='https://x.example/'"))
        assertEquals("/next", RedirectTracer.metaRefresh("<META HTTP-EQUIV=Refresh CONTENT=\"5;url=/next\">"))
        assertNull(RedirectTracer.metaRefresh("<meta name=description content=x>"))
        assertEquals("https://b.example/p", RedirectTracer.resolve("https://a.example/x", "https://u:p@b.example/p"))
        assertNull(RedirectTracer.resolve("https://a.example/", "intent://x#Intent;end"))
        assertEquals("https://a.example/y", RedirectTracer.resolve("https://a.example/x/", "/y"))
    }

    @Test fun redirectFindings() {
        val start = LinkInput.parse("https://short.example/x")!!
        val t = TraceResult(
            hops = listOf(
                Hop("https://short.example/x", "HEAD", 301, next = "https://b.example/", via = "http"),
                Hop("https://b.example/", "HEAD", 302, next = "http://c.example/", via = "http"),
                Hop("http://c.example/", "HEAD", 200),
            ),
            finalUrl = "http://c.example/", finalStatus = 200, finalHeaders = emptyMap(), finalBody = ByteArray(0),
        )
        val codes = RedirectFindings.of(start, t).map { it.code }
        assertTrue("redirect_downgrade" in codes)
        assertTrue("redirect_offsite" in codes)
    }
}
