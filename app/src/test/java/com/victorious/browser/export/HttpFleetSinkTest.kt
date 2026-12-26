package com.victorious.browser.export

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/** [HttpFleetSink] against real local loopback HTTP servers (plain sockets). */
class HttpFleetSinkTest {

    data class Seen(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private class LoopbackServer(private val handler: (Seen, OutputStream) -> Unit) {
        val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val seen = CopyOnWriteArrayList<Seen>()
        @Volatile var running = true
        val base = "http://127.0.0.1:" + socket.localPort

        init {
            Thread {
                while (running) {
                    val s = try { socket.accept() } catch (_: IOException) { break }
                    Thread { handle(s) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }

        private fun handle(s: Socket) {
            s.use { sock ->
                try {
                    sock.soTimeout = 10_000
                    val input = sock.getInputStream()
                    val requestLine = readLine(input) ?: return
                    val parts = requestLine.split(' ')
                    val headers = HashMap<String, String>()
                    while (true) {
                        val h = readLine(input) ?: break
                        if (h.isEmpty()) break
                        val i = h.indexOf(':')
                        if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
                    }
                    val out = sock.getOutputStream()
                    if (headers["expect"]?.contains("100-continue", true) == true) {
                        out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray())
                        out.flush()
                    }
                    val len = headers["content-length"]?.toIntOrNull() ?: 0
                    val body = ByteArray(len)
                    var off = 0
                    while (off < len) {
                        val n = input.read(body, off, len - off)
                        if (n < 0) break
                        off += n
                    }
                    val req = Seen(parts[0], parts.getOrElse(1) { "" }, headers, String(body, 0, off, Charsets.UTF_8))
                    seen += req
                    handler(req, out)
                    out.flush()
                } catch (_: IOException) {
                }
            }
        }

        fun close() {
            running = false
            try { socket.close() } catch (_: IOException) {}
        }
    }

    private lateinit var server: LoopbackServer
    private lateinit var redirectTarget: LoopbackServer

    private val payload = FleetExportPayload(
        targets = listOf("example.test"),
        endpoints = listOf(ExportEndpoint(method = "GET", url = "https://example.test/a?b=1", params = mapOf("b" to "1"), statusCode = 200)),
        findings = listOf(ExportFinding(title = "t", category = "c", severity = "low", url = "https://example.test/a", evidence = "e")),
        exportedAt = 1_700_000_000_000L,
    )

    private fun reply(out: OutputStream, code: Int, body: String = "", headers: Map<String, String> = emptyMap()) {
        val bytes = body.toByteArray()
        val sb = StringBuilder("HTTP/1.1 $code X\r\n")
        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("Content-Length: ").append(bytes.size).append("\r\nConnection: close\r\n\r\n")
        out.write(sb.toString().toByteArray())
        out.write(bytes)
    }

    /** Streams [total] bytes of 'x' without holding them all in memory. */
    private fun replyHuge(out: OutputStream, code: Int, total: Int) {
        out.write("HTTP/1.1 $code X\r\nContent-Length: $total\r\nConnection: close\r\n\r\n".toByteArray())
        val chunk = ByteArray(64 * 1024) { 'x'.code.toByte() }
        var sent = 0
        while (sent < total) {
            val n = minOf(chunk.size, total - sent)
            out.write(chunk, 0, n)
            sent += n
        }
    }

    @Before fun start() {
        redirectTarget = LoopbackServer { _, out -> reply(out, 200, "{\"ok\":true}") }
        server = LoopbackServer { req, out ->
            when (req.path.substringBefore('?')) {
                "/ingest" -> reply(out, 200, "{\"accepted\":true}")
                "/created" -> reply(out, 201, "created")
                "/bad" -> reply(out, 400, "{\"error\":\"bad payload\"}")
                "/boom" -> reply(out, 500, "internal failure")
                "/r302" -> reply(out, 302, "", mapOf("Location" to redirectTarget.base + "/stolen?token=redirect-secret"))
                "/r307" -> reply(out, 307, "", mapOf("Location" to redirectTarget.base + "/stolen?token=redirect-secret"))
                "/huge-ok" -> replyHuge(out, 200, 2 * 1024 * 1024)
                "/huge-err" -> replyHuge(out, 500, 2 * 1024 * 1024)
                else -> reply(out, 404, "nope")
            }
        }
    }

    @After fun stop() {
        server.close()
        redirectTarget.close()
    }

    private fun assertPayloadMatches(body: String) {
        val json = JSONObject(body)
        assertEquals(payload.toJson().toString(), json.toString())
        assertEquals("com.victorious.browser", json.getString("source"))
        assertEquals(1, json.getInt("schemaVersion"))
        assertEquals("example.test", json.getJSONArray("targets").getString(0))
    }

    @Test fun success200PostsExpectedRequest() {
        val r = HttpFleetSink(server.base + "/ingest", "tok-123").send(payload)
        assertTrue(r.detail, r.ok)
        assertEquals(200, r.httpStatus)
        assertTrue(r.detail, r.detail.startsWith("Sent (HTTP 200)."))
        assertTrue(r.detail.contains("accepted"))
        assertEquals(1, server.seen.size)
        val req = server.seen[0]
        assertEquals("POST", req.method)
        assertEquals("/ingest", req.path)
        assertEquals("application/json; charset=utf-8", req.headers["content-type"])
        assertEquals("application/json", req.headers["accept"])
        assertEquals("Bearer tok-123", req.headers["authorization"])
        assertPayloadMatches(req.body)
    }

    @Test fun success201WithoutTokenOmitsAuthorization() {
        val r = HttpFleetSink(server.base + "/created", "   ").send(payload)
        assertTrue(r.detail, r.ok)
        assertEquals(201, r.httpStatus)
        val req = server.seen.single()
        assertEquals("POST", req.method)
        assertEquals("/created", req.path)
        assertNull(req.headers["authorization"])
        assertPayloadMatches(req.body)
    }

    @Test fun clientErrorReturnsFailureWithSnippet() {
        val r = HttpFleetSink(server.base + "/bad").send(payload)
        assertFalse(r.ok)
        assertEquals(400, r.httpStatus)
        assertTrue(r.detail, r.detail.startsWith("HTTP 400."))
        assertTrue(r.detail, r.detail.contains("bad payload"))
    }

    @Test fun serverErrorReturnsFailureWithSnippet() {
        val r = HttpFleetSink(server.base + "/boom").send(payload)
        assertFalse(r.ok)
        assertEquals(500, r.httpStatus)
        assertTrue(r.detail, r.detail.startsWith("HTTP 500."))
        assertTrue(r.detail.contains("internal failure"))
    }

    private fun assertRedirectRefused(path: String, code: Int) {
        val r = HttpFleetSink(server.base + path, "tok-secret").send(payload)
        assertFalse(r.detail, r.ok)
        assertEquals(code, r.httpStatus)
        assertEquals("Endpoint redirected (HTTP $code); redirects are not followed", r.detail)
        assertFalse(r.detail.contains("redirect-secret"))
        assertFalse(r.detail.contains("stolen"))
        assertEquals(1, server.seen.size)
        assertEquals("POST", server.seen[0].method)
        assertTrue("redirect target must not be contacted", redirectTarget.seen.isEmpty())
    }

    @Test fun redirect302IsRefusedAndNotFollowed() = assertRedirectRefused("/r302", 302)

    @Test fun redirect307IsRefusedAndTokenNotLeaked() = assertRedirectRefused("/r307", 307)

    private fun assertHugeBodyBounded(path: String, code: Int, expectOk: Boolean) {
        val started = System.nanoTime()
        val r = HttpFleetSink(server.base + path).send(payload)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(r.detail.take(80), expectOk, r.ok)
        assertEquals(code, r.httpStatus)
        // Prefix plus at most 500 chars of body.
        assertTrue("detail length " + r.detail.length, r.detail.length <= 520)
        assertTrue("took " + elapsedMs + " ms", elapsedMs < 15_000)
    }

    @Test fun oversizedSuccessBodyIsReadBounded() = assertHugeBodyBounded("/huge-ok", 200, true)

    @Test fun oversizedErrorBodyIsReadBounded() = assertHugeBodyBounded("/huge-err", 500, false)

    @Test fun readBoundedCapsBytesAndChars() {
        var readCalls = 0
        val endless = object : InputStream() {
            override fun read(): Int { readCalls++; return 'y'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                readCalls += len
                for (i in 0 until len) b[off + i] = 'y'.code.toByte()
                return len
            }
        }
        val s = HttpFleetSink.readBounded(endless)
        assertEquals(HttpFleetSink.MAX_DETAIL_CHARS, s.length)
        assertTrue(readCalls <= HttpFleetSink.MAX_RESPONSE_BYTES)
        assertEquals("", HttpFleetSink.readBounded(null))
    }

    // ---- Pentest-Swarm-AI B5 contract ----------------------------------------------
    // Simulates the receiver verified from source at Victorious93/Pentest-Swarm-AI@b4e7fd5:
    // internal/api/fleet_exports.go (ingestFleetExport) and internal/api/server.go
    // (route POST /api/v1/fleet/exports under /api/v1, apiKeyMiddleware Bearer fallback).

    private val psaPath = "/api/v1/fleet/exports"
    private val psaKey = "psa-test-key"

    /** Schema v1 payload with an endpoint that has headers and one whose statusCode is null. */
    private val psaPayload = FleetExportPayload(
        targets = listOf("example.test", "api.example.test"),
        endpoints = listOf(
            ExportEndpoint(
                method = "GET",
                url = "https://example.test/a?b=1",
                params = mapOf("b" to "1"),
                headers = mapOf("Accept" to "text/html"),
                statusCode = 200,
            ),
            ExportEndpoint(method = "POST", url = "https://api.example.test/login", statusCode = null),
        ),
        findings = listOf(
            ExportFinding(title = "t", category = "c", severity = "low", url = "https://example.test/a", evidence = "e"),
        ),
        exportedAt = 1_700_000_000_000L,
    )

    private fun psaError(out: OutputStream, code: Int, errCode: String, message: String) =
        reply(out, code, JSONObject().put("error", JSONObject().put("code", errCode).put("message", message)).toString())

    /** Minimal stand-in for the Pentest-Swarm-AI handler, following the verified Go source. */
    private fun psaReceiver(req: Seen, out: OutputStream) {
        if (req.method != "POST" || req.path != psaPath) {
            reply(out, 404, "nope")
            return
        }
        if (req.headers["authorization"] != "Bearer $psaKey") {
            psaError(out, 401, "UNAUTHORIZED", "missing or invalid API key")
            return
        }
        val body = req.body.trim()
        if (body.isEmpty()) {
            psaError(out, 400, "BAD_REQUEST", "Invalid request body: empty body")
            return
        }
        val json = try { JSONObject(body) } catch (_: Exception) {
            psaError(out, 400, "BAD_REQUEST", "Invalid request body")
            return
        }
        if (json.opt("schemaVersion") != 1) {
            psaError(out, 400, "UNSUPPORTED_SCHEMA_VERSION", "unsupported schemaVersion: expected 1")
            return
        }
        if (json.optString("source").isBlank()) {
            psaError(out, 400, "BAD_REQUEST", "source is required")
            return
        }
        // exportedAt: integer epoch ms (what the Kotlin payload emits), or absent/null.
        val exportedAt = json.opt("exportedAt")
        if (exportedAt != null && exportedAt != JSONObject.NULL && exportedAt !is Long && exportedAt !is Int) {
            psaError(out, 400, "BAD_REQUEST", "exportedAt: must be epoch milliseconds or an RFC3339 string")
            return
        }
        val counts = JSONObject()
            .put("targets", json.optJSONArray("targets")?.length() ?: 0)
            .put("endpoints", json.optJSONArray("endpoints")?.length() ?: 0)
            .put("findings", json.optJSONArray("findings")?.length() ?: 0)
        val resp = JSONObject()
            .put("id", "3f0c2a8e-6d1b-4c55-9a0e-7b2d4e6f8a10")
            .put("source", json.getString("source"))
            .put("schemaVersion", 1)
            .put("receivedAt", "2026-12-26T02:40:25.123456789Z")
            .put("counts", counts)
        reply(out, 201, resp.toString(), mapOf("Content-Type" to "application/json"))
    }

    private fun withPsaServer(block: (LoopbackServer) -> Unit) {
        val psa = LoopbackServer { req, out -> psaReceiver(req, out) }
        try { block(psa) } finally { psa.close() }
    }

    @Test fun pentestSwarmContract201Created() = withPsaServer { psa ->
        val r = HttpFleetSink(psa.base + psaPath, psaKey).send(psaPayload)
        assertTrue(r.detail, r.ok)
        assertEquals(201, r.httpStatus)
        assertTrue(r.detail, r.detail.startsWith("Sent (HTTP 201)."))

        val req = psa.seen.single()
        assertEquals("POST", req.method)
        assertEquals(psaPath, req.path)
        assertEquals("Bearer $psaKey", req.headers["authorization"])
        assertEquals("application/json; charset=utf-8", req.headers["content-type"])
        assertEquals("application/json", req.headers["accept"])

        val sent = JSONObject(req.body)
        assertEquals(psaPayload.toJson().toString(), sent.toString())
        assertEquals("com.victorious.browser", sent.getString("source"))
        assertEquals(1, sent.getInt("schemaVersion"))
        assertTrue(sent.get("exportedAt") is Number)
        assertEquals(1_700_000_000_000L, sent.getLong("exportedAt"))
        assertEquals(2, sent.getJSONArray("targets").length())
        val eps = sent.getJSONArray("endpoints")
        assertEquals("1", eps.getJSONObject(0).getJSONObject("params").getString("b"))
        assertEquals("text/html", eps.getJSONObject(0).getJSONObject("headers").getString("Accept"))
        assertEquals(200, eps.getJSONObject(0).getInt("statusCode"))
        assertFalse("headers omitted when absent", eps.getJSONObject(1).has("headers"))
        assertTrue(eps.getJSONObject(1).has("params"))
        assertEquals(JSONObject.NULL, eps.getJSONObject(1).get("statusCode"))
        assertEquals(1, sent.getJSONArray("findings").length())
        assertEquals(2, sent.getJSONObject("counts").getInt("targets"))

        val resp = JSONObject(r.detail.substringAfter("Sent (HTTP 201). "))
        val keys = mutableSetOf<String>()
        resp.keys().forEach { keys += it }
        assertEquals(setOf("id", "source", "schemaVersion", "receivedAt", "counts"), keys)
        assertEquals("3f0c2a8e-6d1b-4c55-9a0e-7b2d4e6f8a10", resp.getString("id"))
        assertEquals("com.victorious.browser", resp.getString("source"))
        assertEquals(1, resp.getInt("schemaVersion"))
        assertTrue(resp.getString("receivedAt").endsWith("Z"))
        val counts = resp.getJSONObject("counts")
        assertEquals(2, counts.getInt("targets"))
        assertEquals(2, counts.getInt("endpoints"))
        assertEquals(1, counts.getInt("findings"))
    }

    private fun assertUnauthorized(r: FleetSink.Result) {
        assertFalse(r.detail, r.ok)
        assertEquals(401, r.httpStatus)
        assertTrue(r.detail, r.detail.startsWith("HTTP 401."))
        val err = JSONObject(r.detail.substringAfter("HTTP 401. ")).getJSONObject("error")
        assertEquals("UNAUTHORIZED", err.getString("code"))
        assertEquals("missing or invalid API key", err.getString("message"))
    }

    @Test fun pentestSwarmContract401WrongToken() = withPsaServer { psa ->
        assertUnauthorized(HttpFleetSink(psa.base + psaPath, "wrong-key").send(psaPayload))
        assertEquals("Bearer wrong-key", psa.seen.single().headers["authorization"])
    }

    @Test fun pentestSwarmContract401MissingToken() = withPsaServer { psa ->
        assertUnauthorized(HttpFleetSink(psa.base + psaPath).send(psaPayload))
        assertNull(psa.seen.single().headers["authorization"])
    }

    @Test fun invalidUrlsAreRefusedBeforeNetwork() {
        val before = server.seen.size
        listOf("", "   ", "ftp://127.0.0.1/ingest", "http://example.com/ingest", "http://8.8.8.8/x", "ht!tp://[bad", "://nope").forEach { url ->
            val r = HttpFleetSink(url, "tok").send(payload)
            assertFalse(url, r.ok)
            assertNotNull(url, r.detail)
            assertNull(url, r.httpStatus)
        }
        assertEquals(before, server.seen.size)
        assertTrue(redirectTarget.seen.isEmpty())
    }
}

private fun readLine(input: InputStream): String? {
    val sb = StringBuilder()
    while (true) {
        val c = input.read()
        if (c < 0) return if (sb.isEmpty()) null else sb.toString()
        if (c == '\n'.code) return sb.toString().removeSuffix("\r")
        sb.append(c.toChar())
    }
}
