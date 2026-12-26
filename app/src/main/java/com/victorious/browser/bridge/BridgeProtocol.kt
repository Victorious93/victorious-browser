package com.victorious.browser.bridge

import org.json.JSONArray
import org.json.JSONObject

/**
 * EXTERNAL_NODE wire protocol — newline-delimited JSON, major = 1.
 *
 * Legacy envelope (still accepted):
 *   BridgeRequest  { id, op, params }
 *   BridgeResponse { id, ok, result?, error? } where error = { category, message }
 *
 * Frozen remote-control envelope v1 (minor = 1) — see [BridgeV1] / [EnvelopeParser]:
 *   { op, requestId, targetNodeRef?, actionRef?, params, nonce, timestampMs,
 *     ttlMs?, destructive?, trigger?, …macro fields }
 * Responses keep the same { id=requestId, ok, result?, error? } shape.
 */
object BridgeProtocol {
    const val BRIDGE_PROTOCOL_MAJOR = 1
    const val BRIDGE_PROTOCOL_MINOR = BridgeV1.PROTOCOL_MINOR

    const val MSG_WHAT_REQUEST = 1
    const val MSG_WHAT_RESPONSE = 2

    const val ACTION = "com.victorious.browser.action.BRIDGE"
    const val BUNDLE_LINE = "line"

    const val OP_CAPABILITIES_GET = "browser.capabilities.get"
    const val OP_OPEN_URL = "browser.open_url"
    const val OP_PANEL_LIST = "browser.panel.list"
    const val OP_PANEL_OPEN = "browser.panel.open"
    const val OP_RECON_SUMMARY = "browser.recon.summary"
    const val OP_PROXY_SET = "browser.proxy.set"
    const val OP_PROXY_STATUS = "browser.proxy.status"

    // Additive page-read, navigation, and confirmation-gated interactive control ops (v1).
    const val OP_TAB_LIST = "browser.tab.list"
    const val OP_PAGE_READ = "browser.page.read"
    const val OP_PAGE_NAVIGATE = "browser.page.navigate"
    const val OP_PAGE_SCROLL = "browser.page.scroll"
    const val OP_PAGE_BACK = "browser.page.back"
    const val OP_PAGE_CLICK = "browser.page.click"
    const val OP_PAGE_TYPE = "browser.page.type"
    const val OP_PAGE_SUBMIT = "browser.page.submit"

    // Additive ad/tracker blocker and tab sandbox ops (v1).
    const val OP_BLOCKER_STATUS = "browser.blocker.status"
    const val OP_BLOCKER_SET = "browser.blocker.set"
    const val OP_SANDBOX_LIST = "browser.sandbox.list"
    const val OP_SANDBOX_OPEN = "browser.sandbox.open"
    const val OP_SANDBOX_DELETE = "browser.sandbox.delete"

    /** Ops that must receive exactly {}. */
    val PARAMETERLESS_OPS: Set<String> = setOf(
        OP_CAPABILITIES_GET,
        OP_PANEL_LIST,
        OP_PROXY_STATUS,
        OP_BLOCKER_STATUS,
        OP_SANDBOX_LIST,
    )

    val ALL_OPERATIONS: List<String> = listOf(
        OP_CAPABILITIES_GET,
        OP_OPEN_URL,
        OP_PANEL_LIST,
        OP_PANEL_OPEN,
        OP_RECON_SUMMARY,
        OP_PROXY_SET,
        OP_PROXY_STATUS,
        OP_TAB_LIST,
        OP_PAGE_READ,
        OP_PAGE_NAVIGATE,
        OP_PAGE_SCROLL,
        OP_PAGE_BACK,
        OP_PAGE_CLICK,
        OP_PAGE_TYPE,
        OP_PAGE_SUBMIT,
        OP_BLOCKER_STATUS,
        OP_BLOCKER_SET,
        OP_SANDBOX_LIST,
        OP_SANDBOX_OPEN,
        OP_SANDBOX_DELETE,
    )

    data class BrowserOpSpec(
        val op: String,
        val kind: String,
        val requiresConfirm: Boolean,
        val params: List<String>,
    )

    val BROWSER_OPERATION_SPECS: List<BrowserOpSpec> = listOf(
        BrowserOpSpec(OP_CAPABILITIES_GET, "read", requiresConfirm = false, params = emptyList()),
        BrowserOpSpec(OP_OPEN_URL, "navigate", requiresConfirm = false, params = listOf("url")),
        BrowserOpSpec(OP_PANEL_LIST, "read", requiresConfirm = false, params = emptyList()),
        BrowserOpSpec(OP_PANEL_OPEN, "navigate", requiresConfirm = false, params = listOf("panel_id")),
        BrowserOpSpec(OP_RECON_SUMMARY, "read", requiresConfirm = false, params = listOf("limit?", "since?")),
        BrowserOpSpec(OP_PROXY_SET, "action", requiresConfirm = false, params = listOf("enabled")),
        BrowserOpSpec(OP_PROXY_STATUS, "read", requiresConfirm = false, params = emptyList()),
        BrowserOpSpec(OP_TAB_LIST, "read", requiresConfirm = false, params = listOf("limit?")),
        BrowserOpSpec(OP_PAGE_READ, "read", requiresConfirm = false, params = listOf("tabId?", "maxChars?", "maxElements?")),
        BrowserOpSpec(OP_PAGE_NAVIGATE, "navigate", requiresConfirm = false, params = listOf("url", "tabId?")),
        BrowserOpSpec(OP_PAGE_SCROLL, "navigate", requiresConfirm = false, params = listOf("direction?", "deltaY?", "tabId?")),
        BrowserOpSpec(OP_PAGE_BACK, "navigate", requiresConfirm = false, params = listOf("tabId?")),
        BrowserOpSpec(OP_PAGE_CLICK, "action", requiresConfirm = true, params = listOf("ref", "tabId?", "confirmId?")),
        BrowserOpSpec(OP_PAGE_TYPE, "action", requiresConfirm = true, params = listOf("ref", "text", "clear?", "tabId?", "confirmId?")),
        BrowserOpSpec(OP_PAGE_SUBMIT, "action", requiresConfirm = true, params = listOf("ref", "tabId?", "confirmId?")),
        BrowserOpSpec(OP_BLOCKER_STATUS, "read", requiresConfirm = false, params = emptyList()),
        BrowserOpSpec(OP_BLOCKER_SET, "action", requiresConfirm = false, params = listOf("enabled")),
        BrowserOpSpec(OP_SANDBOX_LIST, "read", requiresConfirm = false, params = emptyList()),
        BrowserOpSpec(OP_SANDBOX_OPEN, "navigate", requiresConfirm = false, params = listOf("sandboxId", "url?")),
        BrowserOpSpec(OP_SANDBOX_DELETE, "action", requiresConfirm = true, params = listOf("sandboxId", "confirmId?")),
    )

    /** Bounds advertised for the blocker / sandbox ops. */
    const val MAX_SANDBOXES_LISTED = 100
    const val MAX_SANDBOX_ID_CHARS = 50

    fun browserOperationsJson(): JSONArray {
        val arr = JSONArray()
        BROWSER_OPERATION_SPECS.forEach { s ->
            arr.put(
                JSONObject()
                    .put("op", s.op)
                    .put("kind", s.kind)
                    .put("requiresConfirm", s.requiresConfirm)
                    .put("params", JSONArray(s.params)),
            )
        }
        return arr
    }

    fun pageControlLimitsJson(): JSONObject = JSONObject()
        .put("maxTabs", PageDomScripts.MAX_TABS)
        .put("minReadChars", PageDomScripts.MIN_READ_CHARS)
        .put("defaultReadChars", PageDomScripts.DEFAULT_READ_CHARS)
        .put("maxReadChars", PageDomScripts.MAX_READ_CHARS)
        .put("minElements", PageDomScripts.MIN_ELEMENTS)
        .put("defaultElements", PageDomScripts.DEFAULT_ELEMENTS)
        .put("maxElements", PageDomScripts.MAX_ELEMENTS)
        .put("maxTypeChars", PageDomScripts.MAX_TYPE_CHARS)
        .put("maxUrlChars", PageDomScripts.MAX_URL_CHARS)
        .put("maxScrollDeltaY", PageDomScripts.MAX_SCROLL_DELTA_Y)
        .put("confirmTtlMs", PageActionGate.CONFIRM_TTL_MS)
}

enum class BridgeErrorCategory(val wire: String) {
    INVALID_PARAMETERS("invalid_parameters"),
    NOT_PAIRED("not_paired"),
    NOT_FOUND("not_found"),
    PROXY_ERROR("proxy_error"),
    INTERNAL("internal"),
    REQUIRES_CONFIRM("requires_confirm"),
}

data class BridgeRequest(
    val id: String,
    val op: String,
    val params: JSONObject,
)

data class BridgeError(
    val category: BridgeErrorCategory,
    val message: String,
)

data class BridgeResponse(
    val id: String,
    val ok: Boolean,
    val result: JSONObject? = null,
    val error: BridgeError? = null,
)

object BridgeCodec {
    fun parseRequestLine(line: String): BridgeRequest {
        val o = JSONObject(line.trim())
        val id = o.getString("id")
        val op = o.getString("op")
        val params = o.optJSONObject("params") ?: JSONObject()
        return BridgeRequest(id = id, op = op, params = params)
    }

    fun encodeResponse(resp: BridgeResponse): String {
        val o = JSONObject()
        o.put("id", resp.id)
        o.put("ok", resp.ok)
        if (resp.result != null) o.put("result", resp.result)
        if (resp.error != null) {
            o.put(
                "error",
                JSONObject()
                    .put("category", resp.error.category.wire)
                    .put("message", resp.error.message),
            )
        }
        return o.toString()
    }

    fun ok(id: String, result: JSONObject): BridgeResponse =
        BridgeResponse(id = id, ok = true, result = result)

    fun err(id: String, category: BridgeErrorCategory, message: String): BridgeResponse =
        BridgeResponse(id = id, ok = false, error = BridgeError(category, message))

    /** True iff [params] is exactly an empty object {}. */
    fun isEmptyParams(params: JSONObject): Boolean = params.length() == 0

    fun requireEmptyParams(req: BridgeRequest): BridgeResponse? {
        if (req.op in BridgeProtocol.PARAMETERLESS_OPS && !isEmptyParams(req.params)) {
            return err(
                req.id,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "op ${req.op} requires exactly {}",
            )
        }
        return null
    }
}
