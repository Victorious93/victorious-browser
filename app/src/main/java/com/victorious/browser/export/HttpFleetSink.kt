package com.victorious.browser.export

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTP sink: POST the export JSON to a user-configured local/mesh endpoint
 * (intended for the HackerAI-Commander / Pentest-Swarm-AI web APIs), with an
 * optional bearer token.
 *
 * Security: plain http is only sent to private/loopback/mesh hosts ([EndpointSecurity]);
 * public hosts need https, since the payload is recon evidence and may carry a bearer token.
 * Redirects are never followed, so the bearer token and payload are not replayed to a
 * different location. Response bodies are read only up to [MAX_RESPONSE_BYTES].
 *
 * Status: EXPERIMENTAL. The contract below is unconfirmed, so the UI labels this sink as such.
 *
 * TODO(contract): The exact request path, headers and body shape expected by
 * HackerAI-Commander and Pentest-Swarm-AI are NOT confirmed. The full endpoint
 * URL and auth token are user-supplied via [ExportSettings]; this sink just
 * POSTs the generic payload as `application/json`. Confirm the real contract
 * with those tools' owners before relying on it in production.
 */
class HttpFleetSink(
    private val endpointUrl: String,
    private val bearerToken: String = "",
) : FleetSink {
    override val id = "http"
    override val label = "HTTP (fleet web API) - experimental"

    override fun send(payload: FleetExportPayload): FleetSink.Result {
        if (endpointUrl.isBlank()) {
            return FleetSink.Result(ok = false, detail = "No endpoint URL configured.")
        }
        EndpointSecurity.cleartextProblem(endpointUrl)?.let {
            return FleetSink.Result(ok = false, detail = it)
        }
        val url = try {
            URL(endpointUrl)
        } catch (e: Exception) {
            return FleetSink.Result(ok = false, detail = "Invalid endpoint URL: ${e.message}")
        }
        val body = payload.toJsonString(indent = 0).toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        return try {
            val c = url.openConnection() as HttpURLConnection
            conn = c
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            // Never follow redirects: a redirect would replay the bearer token and the
            // evidence payload to another location, and fixed-length streaming mode
            // cannot retry a redirected request.
            c.instanceFollowRedirects = false
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "application/json")
            if (bearerToken.isNotBlank()) {
                c.setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val resp = readBounded(stream)
            when {
                code in 300..399 -> FleetSink.Result(
                    ok = false,
                    // The Location header is deliberately not echoed: it may carry tokens in its query.
                    detail = "Endpoint redirected (HTTP $code); redirects are not followed",
                    httpStatus = code,
                )
                code in 200..299 -> FleetSink.Result(ok = true, detail = "Sent (HTTP $code). $resp", httpStatus = code)
                else -> FleetSink.Result(ok = false, detail = "HTTP $code. $resp", httpStatus = code)
            }
        } catch (t: Throwable) {
            FleetSink.Result(ok = false, detail = "Send failed: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        /** Most bytes read from a response body before the rest is discarded. */
        const val MAX_RESPONSE_BYTES = 4 * 1024

        /** Most characters of the response body kept in the result message. */
        const val MAX_DETAIL_CHARS = 500

        /** Reads at most [MAX_RESPONSE_BYTES] and returns at most [MAX_DETAIL_CHARS] characters. */
        internal fun readBounded(stream: InputStream?): String {
            if (stream == null) return ""
            val buf = ByteArray(MAX_RESPONSE_BYTES)
            var off = 0
            try {
                stream.use { input ->
                    while (off < buf.size) {
                        val n = input.read(buf, off, buf.size - off)
                        if (n < 0) break
                        off += n
                    }
                }
            } catch (_: Exception) {
                // Keep whatever arrived before the stream failed.
            }
            return String(buf, 0, off, Charsets.UTF_8).trim().take(MAX_DETAIL_CHARS)
        }
    }
}
