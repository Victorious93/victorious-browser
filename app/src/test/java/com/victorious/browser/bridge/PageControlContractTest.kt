package com.victorious.browser.bridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pure JVM tests for PageActionGate, PageDomScripts, and BridgeProtocol specs. */
class PageControlContractTest {

    @Before
    fun setUp() {
        PageActionGate.reset()
    }

    @After
    fun tearDown() {
        PageActionGate.reset()
    }

    // --- PageActionGate ---

    @Test
    fun gateRequiresExplicitApprovalAndConsumesOnce() {
        var now = 10_000L
        PageActionGate.clock = { now }
        val fp = PageActionGate.computeFingerprint("browser.page.click", "t1", "el-3")

        val pending = PageActionGate.requestConfirmation(
            op = "browser.page.click",
            tabId = "t1",
            url = "https://example.com/",
            summary = "Click el-3",
            fingerprint = fp,
        )
        assertTrue(pending.confirmId.startsWith("cfm-"))
        assertEquals(pending.confirmId, PageActionGate.pending.value?.confirmId)
        assertEquals(now + PageActionGate.CONFIRM_TTL_MS, pending.expiresAtMs)

        // Still pending before owner approves.
        assertEquals(
            PageActionGate.ConsumeResult.PENDING,
            PageActionGate.consumeApproval(pending.confirmId, fp),
        )

        // Approve -> consumes exactly once.
        assertTrue(PageActionGate.approve(pending.confirmId))
        assertNull(PageActionGate.pending.value)
        assertEquals(
            PageActionGate.ConsumeResult.APPROVED,
            PageActionGate.consumeApproval(pending.confirmId, fp),
        )

        // Replay must fail.
        assertEquals(
            PageActionGate.ConsumeResult.ALREADY_USED,
            PageActionGate.consumeApproval(pending.confirmId, fp),
        )
    }

    @Test
    fun gateRejectsMismatchedFingerprint() {
        val fpClick1 = PageActionGate.computeFingerprint("browser.page.click", "t1", "el-1")
        val fpClick2 = PageActionGate.computeFingerprint("browser.page.click", "t1", "el-2")
        val pending = PageActionGate.requestConfirmation(
            op = "browser.page.click",
            tabId = "t1",
            url = "https://example.com/",
            summary = "Click el-1",
            fingerprint = fpClick1,
        )
        assertTrue(PageActionGate.approve(pending.confirmId))
        assertEquals(
            PageActionGate.ConsumeResult.FINGERPRINT_MISMATCH,
            PageActionGate.consumeApproval(pending.confirmId, fpClick2),
        )
    }

    @Test
    fun gateRejectsRejectedAndExpiredConfirmations() {
        var now = 50_000L
        PageActionGate.clock = { now }
        val fp = PageActionGate.computeFingerprint("browser.page.submit", "t1", "el-5")

        val p1 = PageActionGate.requestConfirmation("browser.page.submit", "t1", "https://a.test", "Submit", fp)
        assertTrue(PageActionGate.reject(p1.confirmId))
        assertEquals(
            PageActionGate.ConsumeResult.REJECTED,
            PageActionGate.consumeApproval(p1.confirmId, fp),
        )

        val p2 = PageActionGate.requestConfirmation("browser.page.submit", "t1", "https://a.test", "Submit", fp)
        assertTrue(PageActionGate.approve(p2.confirmId))
        now += PageActionGate.CONFIRM_TTL_MS + 1L
        assertEquals(
            PageActionGate.ConsumeResult.EXPIRED,
            PageActionGate.consumeApproval(p2.confirmId, fp),
        )
        assertEquals(
            PageActionGate.ConsumeResult.NOT_FOUND,
            PageActionGate.consumeApproval("cfm-doesnotexist", fp),
        )
    }

    // --- PageDomScripts ---

    @Test
    fun refValidationAcceptsOnlyCanonicalRefs() {
        assertTrue(PageDomScripts.isValidRef("el-1"))
        assertTrue(PageDomScripts.isValidRef("el-42"))
        assertTrue(PageDomScripts.isValidRef("el-999999"))
        for (bad in listOf("", "el-0", "el--1", "el-1;alert(1)", "#login", "button", "el-1000000")) {
            assertFalse("should reject $bad", PageDomScripts.isValidRef(bad))
        }
    }

    @Test
    fun sensitiveInputDetectionCatchesPasswordsOtpAndCards() {
        assertTrue(PageDomScripts.isSensitiveInput(type = "password"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "hidden"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", autocomplete = "current-password"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", autocomplete = "new-password"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", autocomplete = "one-time-code"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", autocomplete = "cc-number"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", autocomplete = "cc-csc"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", name = "user_passwd"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", id = "otpCode"))
        assertTrue(PageDomScripts.isSensitiveInput(type = "text", ariaLabel = "Credit Card CVV"))

        assertFalse(PageDomScripts.isSensitiveInput(type = "text", name = "q", ariaLabel = "Search"))
        assertFalse(PageDomScripts.isSensitiveInput(type = "email", autocomplete = "email", name = "email"))
    }

    @Test
    fun sanitizeHrefAllowsSafeAndDropsDangerousSchemes() {
        assertEquals("https://example.com/a", PageDomScripts.sanitizeHref("https://example.com/a"))
        assertEquals("http://127.0.0.1:8080/", PageDomScripts.sanitizeHref("http://127.0.0.1:8080/"))
        assertEquals("/docs/intro", PageDomScripts.sanitizeHref("/docs/intro"))
        assertEquals("#top", PageDomScripts.sanitizeHref("#top"))
        for (bad in listOf(
            "javascript:alert(1)",
            "JAVASCRIPT:void(0)",
            "data:text/html,<script>alert(1)</script>",
            "blob:https://example.com/uuid",
            "vbscript:msgbox(1)",
            "file:///etc/passwd",
            "intent://scan/#Intent;end",
        )) {
            assertEquals("should strip $bad", "", PageDomScripts.sanitizeHref(bad))
        }
    }

    @Test
    fun readScriptNeverAccessesCookiesOrStorage() {
        val js = PageDomScripts.buildReadScript(4096, 50)
        assertFalse(js.contains("document.cookie"))
        assertFalse(js.contains("localStorage"))
        assertFalse(js.contains("sessionStorage"))
        assertFalse(js.contains("indexedDB"))
        assertFalse(js.contains(".value"))
    }

    @Test
    fun typeScriptIncludesSensitiveGuardAndEscapesText() {
        val js = PageDomScripts.buildTypeScript("el-2", "hello \"world\";\nalert(1)", clear = true)
        assertTrue(js.contains("isSensitive(el)"))
        assertTrue(js.contains("sensitive_field"))
        // JSONObject.quote escapes quotes and newlines safely.
        assertTrue(js.contains("hello \\\"world\\\";\\nalert(1)"))
    }

    @Test
    fun sanitizeReadPayloadBoundsAndRedactsSensitiveFields() {
        val raw = JSONObject()
            .put("url", "https://example.com/login")
            .put("title", "Sign in")
            .put("visibleText", "A".repeat(500))
            .put("totalChars", 500)
            .put(
                "elements",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("ref", "el-1")
                            .put("tag", "input")
                            .put("type", "password")
                            .put("label", "Password")
                            .put("text", "supersecret")
                            .put("placeholder", "Enter password"),
                    )
                    .put(
                        JSONObject()
                            .put("ref", "el-2")
                            .put("tag", "a")
                            .put("text", "Click me")
                            .put("href", "javascript:alert(1)"),
                    )
                    .put(
                        JSONObject()
                            .put("ref", "bad-ref")
                            .put("tag", "button")
                            .put("text", "Ignored"),
                    )
                    .put(
                        JSONObject()
                            .put("ref", "el-3")
                            .put("tag", "button")
                            .put("text", "Extra truncated"),
                    ),
            )

        val clean = PageDomScripts.sanitizeReadPayload("tab-1", raw, maxChars = 256, maxElements = 3)
        assertEquals("tab-1", clean.getString("tabId"))
        assertTrue(clean.getBoolean("untrustedContent"))
        assertEquals(PageDomScripts.UNTRUSTED_CONTENT_NOTICE, clean.getString("contentNotice"))
        assertEquals(256, clean.getString("visibleText").length)
        assertTrue(clean.getBoolean("truncated"))
        assertEquals(500, clean.getInt("totalChars"))
        assertTrue(clean.getBoolean("elementsTruncated"))

        val elems = clean.getJSONArray("elements")
        assertEquals(2, elems.length()) // bad-ref dropped, el-3 beyond maxElements=3
        val pw = elems.getJSONObject(0)
        assertTrue(pw.getBoolean("redacted"))
        assertEquals("", pw.getString("text"))
        assertEquals("", pw.getString("placeholder"))
        val link = elems.getJSONObject(1)
        assertFalse(link.getBoolean("redacted"))
        assertEquals("", link.getString("href"))
    }

    // --- Protocol metadata ---

    @Test
    fun protocolSpecsAdvertiseConfirmRequirementsAccurately() {
        val byOp = BridgeProtocol.BROWSER_OPERATION_SPECS.associateBy { it.op }
        assertEquals(BridgeProtocol.ALL_OPERATIONS.toSet(), byOp.keys)
        assertEquals(BridgeProtocol.ALL_OPERATIONS.toSet(), BridgeV1.ACTION_REFS)

        for (confirmOp in listOf(
            BridgeProtocol.OP_PAGE_CLICK,
            BridgeProtocol.OP_PAGE_TYPE,
            BridgeProtocol.OP_PAGE_SUBMIT,
        )) {
            assertNotNull(byOp[confirmOp])
            assertTrue("expected requiresConfirm for $confirmOp", byOp[confirmOp]!!.requiresConfirm)
        }
        for (freeOp in listOf(
            BridgeProtocol.OP_TAB_LIST,
            BridgeProtocol.OP_PAGE_READ,
            BridgeProtocol.OP_PAGE_NAVIGATE,
            BridgeProtocol.OP_PAGE_SCROLL,
            BridgeProtocol.OP_PAGE_BACK,
        )) {
            assertNotNull(byOp[freeOp])
            assertFalse("expected no confirm for $freeOp", byOp[freeOp]!!.requiresConfirm)
        }
    }
}
