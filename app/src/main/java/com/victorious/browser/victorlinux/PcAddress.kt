package com.victorious.browser.victorlinux

import java.net.URI
import java.util.Locale

/**
 * One VictorLinux PC's gateway origin: scheme, host and port, nothing else. The Bearer key is only
 * ever sent to this exact origin (see [PcAddress.sameOrigin]). Pure, so it is unit-tested.
 */
data class PcOrigin(val scheme: String, val host: String, val port: Int) {
    /** "https://host:port", with an IPv6 host in brackets. */
    val base: String
        get() = "$scheme://${if (host.contains(':')) "[$host]" else host}:$port"

    fun url(path: String): String = base + (if (path.startsWith("/")) path else "/$path")

    val isPlain: Boolean get() = scheme == "http"

    companion object {
        fun fromBase(text: String?): PcOrigin? =
            text?.let { (PcAddress.parse(it, allowPlain = true) as? PcAddress.Parsed.Ok)?.origin }
    }
}

object PcAddress {
    const val DEFAULT_PORT = 8080

    sealed interface Parsed {
        data class Ok(val origin: PcOrigin, val loopback: Boolean) : Parsed

        data class Error(val message: String) : Parsed
    }

    /**
     * Reads what the owner typed: a host, host:port or full URL. The scheme defaults to https and
     * the port to 8080. Plain http is refused unless [allowPlain] (the owner said it is a trusted
     * private link or tunnel). A path other than the gateway's own "/v1", a user name, a query or a
     * fragment is refused, so nothing else can ride along with the key.
     */
    fun parse(input: String, allowPlain: Boolean): Parsed {
        val text = input.trim()
        if (text.isEmpty()) return Parsed.Error("Enter the PC's address.")
        if (text.any { it.isWhitespace() }) return Parsed.Error("The address can't have spaces.")
        val withScheme = if ("://" in text) text else "https://$text"
        val uri =
            try {
                URI(withScheme)
            } catch (_: Exception) {
                return Parsed.Error("That doesn't look like an address.")
            }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "https" && scheme != "http") return Parsed.Error("Use an https:// address.")
        if (scheme == "http" && !allowPlain) {
            return Parsed.Error("Plain http sends your key unencrypted. Use https, or tick Trusted private link.")
        }
        if (uri.rawUserInfo != null) return Parsed.Error("Leave out the user name; the key goes in its own box.")
        if (uri.rawQuery != null || uri.rawFragment != null) return Parsed.Error("Leave out anything after ? or #.")
        val path = uri.rawPath.orEmpty().trimEnd('/')
        if (path.isNotEmpty() && path != "/v1") return Parsed.Error("Enter only the PC's address and port, with no path.")
        val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
        if (host.isNullOrEmpty()) return Parsed.Error("That doesn't look like an address.")
        val port = if (uri.port == -1) DEFAULT_PORT else uri.port
        if (port !in 1..65535) return Parsed.Error("The port must be between 1 and 65535.")
        return Parsed.Ok(PcOrigin(scheme, host, port), isLoopback(host))
    }

    /** 127.0.0.1, localhost and ::1 on a phone are the phone, so they only work through a tunnel. */
    fun isLoopback(host: String): Boolean {
        val h = host.lowercase(Locale.ROOT).removePrefix("[").removeSuffix("]")
        return h == "localhost" || h == "::1" || h == "0:0:0:0:0:0:0:1" || h.startsWith("127.")
    }

    /**
     * True only when [url] has exactly the saved scheme, host and port. Used before every request
     * that carries the key, so no redirect, other port or other host ever gets it.
     */
    fun sameOrigin(saved: PcOrigin, url: String): Boolean {
        val u =
            try {
                URI(url)
            } catch (_: Exception) {
                return false
            }
        val scheme = u.scheme?.lowercase(Locale.ROOT) ?: return false
        if (u.rawUserInfo != null) return false
        val host = u.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT) ?: return false
        val port =
            when {
                u.port != -1 -> u.port
                scheme == "https" -> 443
                scheme == "http" -> 80
                else -> return false
            }
        return scheme == saved.scheme && host == saved.host && port == saved.port
    }
}
