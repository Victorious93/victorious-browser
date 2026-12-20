package com.victorious.browser.bridge

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * On-device owner confirmation gate for interactive browser page-mutation ops
 * (browser.page.click, browser.page.type, browser.page.submit).
 *
 * Flow:
 *  1. Controller calls a mutation op without confirmId.
 *  2. Bridge creates a [PendingPageAction] bound to a SHA-256 fingerprint of
 *     (op, tabId, ref, text?, clear?) with a 120 s TTL, exposes it on [pending]
 *     for the in-app owner confirmation dialog, and returns REQUIRES_CONFIRM
 *     with { confirmId, op, tabId, url, summary, expiresAtMs }.
 *  3. Owner taps Approve (or Reject) in Victorious Browser.
 *  4. Controller retries the exact same op + params with confirmId.
 *  5. Bridge calls [consumeApproval]: succeeds once iff approved, unexpired,
 *     and the action fingerprint matches exactly.
 */
object PageActionGate {
    const val CONFIRM_TTL_MS = 120_000L
    private const val MAX_TRACKED = 64

    data class PendingPageAction(
        val confirmId: String,
        val op: String,
        val tabId: String,
        val url: String,
        val summary: String,
        val fingerprint: String,
        val createdAtMs: Long,
        val expiresAtMs: Long,
    )

    enum class ConsumeResult(val reason: String) {
        APPROVED("approved"),
        NOT_FOUND("unknown confirmId"),
        PENDING("owner confirmation still pending"),
        REJECTED("owner rejected action"),
        EXPIRED("confirmation expired"),
        FINGERPRINT_MISMATCH("confirmation does not match requested action"),
        ALREADY_USED("confirmation already consumed"),
    }

    private enum class State { PENDING, APPROVED, REJECTED, CONSUMED }

    private data class Record(
        val action: PendingPageAction,
        var state: State,
    )

    private val lock = Any()
    private val rng = SecureRandom()
    private val records = LinkedHashMap<String, Record>()

    private val _pending = MutableStateFlow<PendingPageAction?>(null)
    val pending: StateFlow<PendingPageAction?> = _pending.asStateFlow()

    @Volatile
    var clock: () -> Long = { System.currentTimeMillis() }

    fun computeFingerprint(
        op: String,
        tabId: String,
        ref: String,
        text: String? = null,
        clear: Boolean? = null,
    ): String {
        val md = MessageDigest.getInstance("SHA-256")
        fun feed(label: String, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            md.update("$label:${bytes.size}:".toByteArray(Charsets.UTF_8))
            md.update(bytes)
            md.update('\n'.code.toByte())
        }
        feed("op", op)
        feed("tabId", tabId)
        feed("ref", ref)
        if (text != null) feed("text", text)
        if (clear != null) feed("clear", clear.toString())
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun requestConfirmation(
        op: String,
        tabId: String,
        url: String,
        summary: String,
        fingerprint: String,
        nowMs: Long = clock(),
    ): PendingPageAction {
        synchronized(lock) {
            pruneLocked(nowMs)
            val confirmId = generateConfirmId()
            val action = PendingPageAction(
                confirmId = confirmId,
                op = op,
                tabId = tabId,
                url = url,
                summary = summary,
                fingerprint = fingerprint,
                createdAtMs = nowMs,
                expiresAtMs = nowMs + CONFIRM_TTL_MS,
            )
            records[confirmId] = Record(action, State.PENDING)
            trimLocked()
            _pending.value = action
            return action
        }
    }

    fun approve(confirmId: String, nowMs: Long = clock()): Boolean {
        synchronized(lock) {
            val rec = records[confirmId] ?: return false
            if (rec.state != State.PENDING) return false
            if (nowMs > rec.action.expiresAtMs) {
                refreshPendingLocked(nowMs)
                return false
            }
            rec.state = State.APPROVED
            refreshPendingLocked(nowMs)
            return true
        }
    }

    fun reject(confirmId: String): Boolean {
        synchronized(lock) {
            val rec = records[confirmId] ?: return false
            if (rec.state != State.PENDING) return false
            rec.state = State.REJECTED
            refreshPendingLocked(clock())
            return true
        }
    }

    fun consumeApproval(
        confirmId: String,
        expectedFingerprint: String,
        nowMs: Long = clock(),
    ): ConsumeResult {
        synchronized(lock) {
            val rec = records[confirmId] ?: return ConsumeResult.NOT_FOUND
            if (rec.state == State.CONSUMED) return ConsumeResult.ALREADY_USED
            if (rec.state == State.REJECTED) return ConsumeResult.REJECTED
            if (nowMs > rec.action.expiresAtMs) {
                refreshPendingLocked(nowMs)
                return ConsumeResult.EXPIRED
            }
            if (rec.state == State.PENDING) return ConsumeResult.PENDING
            if (rec.action.fingerprint != expectedFingerprint) {
                return ConsumeResult.FINGERPRINT_MISMATCH
            }
            rec.state = State.CONSUMED
            return ConsumeResult.APPROVED
        }
    }

    /** Test helper. */
    fun reset() {
        synchronized(lock) {
            records.clear()
            _pending.value = null
            clock = { System.currentTimeMillis() }
        }
    }

    private fun generateConfirmId(): String {
        val bytes = ByteArray(12)
        rng.nextBytes(bytes)
        return "cfm-" + bytes.joinToString("") { "%02x".format(it) }
    }

    private fun pruneLocked(nowMs: Long) {
        val it = records.entries.iterator()
        while (it.hasNext()) {
            val (_, rec) = it.next()
            if (nowMs > rec.action.expiresAtMs + CONFIRM_TTL_MS) {
                it.remove()
            }
        }
        refreshPendingLocked(nowMs)
    }

    private fun trimLocked() {
        while (records.size > MAX_TRACKED) {
            val oldestKey = records.keys.firstOrNull() ?: break
            records.remove(oldestKey)
        }
    }

    private fun refreshPendingLocked(nowMs: Long) {
        _pending.value = records.values
            .lastOrNull { it.state == State.PENDING && nowMs <= it.action.expiresAtMs }
            ?.action
    }
}
