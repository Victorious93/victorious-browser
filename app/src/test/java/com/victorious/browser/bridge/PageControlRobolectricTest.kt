package com.victorious.browser.bridge

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Robolectric tests for additive browser page-read & confirmation-gated control ops. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PageControlRobolectricTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var dispatcher: BridgeDispatcher
    private lateinit var fakeController: FakeBrowserPageController

    @Before
    fun setUp() {
        BridgeRobolectricSupport.resetBridgeSettings()
        PageActionGate.reset()
        BrowserPageBridge.reset()
        dispatcher = BridgeDispatcher(ctx)
        fakeController = FakeBrowserPageController()
        BrowserPageBridge.attach(fakeController)
    }

    @After
    fun tearDown() {
        BrowserPageBridge.reset()
        PageActionGate.reset()
    }

    private fun req(op: String, params: JSONObject = JSONObject(), id: String = "p1") =
        BridgeRequest(id = id, op = op, params = params)

    private fun v1(op: String, actionRef: String? = null, params: JSONObject = JSONObject()) =
        EnvelopeV1(
            op = op,
            requestId = "v1-p1",
            targetNodeRef = null,
            actionRef = actionRef,
            params = params,
            nonce = "abcdef0123456789abcdef0123456789",
            timestampMs = System.currentTimeMillis(),
            ttlMs = BridgeV1.TTL_DEFAULT_MS,
            destructive = false,
            trigger = JSONObject(),
        )

    // --- Capabilities ---

    @Test
    fun capabilitiesAdvertiseNewBrowserOpsAndLimits() {
        val leg = dispatcher.dispatch(req(BridgeProtocol.OP_CAPABILITIES_GET))
        assertTrue(leg.ok)
        val legRes = leg.result!!
        val legSpecs = legRes.getJSONArray("browser_operations")
        assertEquals(BridgeProtocol.ALL_OPERATIONS.size, legSpecs.length())
        assertEquals(PageActionGate.CONFIRM_TTL_MS, legRes.getJSONObject("page_control_limits").getLong("confirmTtlMs"))

        val v1r = dispatcher.dispatchV1(v1(BridgeV1.OP_CAPABILITIES_GET))
        assertTrue(v1r.ok)
        val v1Res = v1r.result!!
        val actionRefs = v1Res.getJSONArray("action_refs")
        val listed = (0 until actionRefs.length()).map { actionRefs.getString(it) }
        assertTrue(listed.contains(BridgeProtocol.OP_TAB_LIST))
        assertTrue(listed.contains(BridgeProtocol.OP_PAGE_READ))
        assertTrue(listed.contains(BridgeProtocol.OP_PAGE_CLICK))
        assertTrue(listed.contains(BridgeProtocol.OP_PAGE_TYPE))
        assertTrue(listed.contains(BridgeProtocol.OP_PAGE_SUBMIT))
        assertEquals(PageDomScripts.MAX_READ_CHARS, v1Res.getJSONObject("page_control_limits").getInt("maxReadChars"))
    }

    // --- browser.tab.list ---

    @Test
    fun tabListReturnsTabsAndRedactsPrivateTabs() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_TAB_LIST))
        assertTrue(r.ok)
        val res = r.result!!
        assertTrue(res.getBoolean("attached"))
        assertEquals(2, res.getInt("count"))
        assertEquals("tab-1", res.getString("activeTabId"))

        val tabs = res.getJSONArray("tabs")
        val t1 = tabs.getJSONObject(0)
        assertEquals("tab-1", t1.getString("tabId"))
        assertEquals("https://example.com/app", t1.getString("url"))
        assertFalse(t1.getBoolean("isPrivate"))
        assertFalse(t1.getBoolean("redacted"))

        val t2 = tabs.getJSONObject(1)
        assertEquals("tab-priv", t2.getString("tabId"))
        assertTrue(t2.getBoolean("isPrivate"))
        assertTrue(t2.getBoolean("redacted"))
        assertEquals("", t2.getString("url"))
        assertEquals("", t2.getString("title"))
    }

    @Test
    fun tabListWhenDetachedReturnsEmptyNotCrashing() {
        BrowserPageBridge.reset()
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_TAB_LIST))
        assertTrue(r.ok)
        assertFalse(r.result!!.getBoolean("attached"))
        assertEquals(0, r.result!!.getInt("count"))
    }

    // --- browser.page.read ---

    @Test
    fun pageReadReturnsSanitizedContentAndRefusesPrivateTab() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_READ, JSONObject().put("maxChars", 512)))
        assertTrue(r.ok)
        val res = r.result!!
        assertEquals("tab-1", res.getString("tabId"))
        assertTrue(res.getBoolean("untrustedContent"))
        assertEquals(PageDomScripts.UNTRUSTED_CONTENT_NOTICE, res.getString("contentNotice"))
        val elems = res.getJSONArray("elements")
        assertEquals(2, elems.length())
        // Password element must be redacted.
        val pw = elems.getJSONObject(1)
        assertTrue(pw.getBoolean("redacted"))
        assertEquals("", pw.getString("text"))
        assertEquals("", pw.getString("placeholder"))

        val priv = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_READ, JSONObject().put("tabId", "tab-priv")))
        assertFalse(priv.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, priv.error!!.category)
    }

    @Test
    fun pageReadReturnsNotFoundWhenNoPageAttachedOrUnknownTab() {
        val unknown = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_READ, JSONObject().put("tabId", "nope")))
        assertFalse(unknown.ok)
        assertEquals(BridgeErrorCategory.NOT_FOUND, unknown.error!!.category)

        BrowserPageBridge.reset()
        val detached = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_READ))
        assertFalse(detached.ok)
        assertEquals(BridgeErrorCategory.NOT_FOUND, detached.error!!.category)
    }

    // --- browser.page.navigate / scroll / back ---

    @Test
    fun pageNavigateValidatesSchemeAndUpdatesTab() {
        val ok = dispatcher.dispatch(
            req(BridgeProtocol.OP_PAGE_NAVIGATE, JSONObject().put("url", "https://victorious.test/panel")),
        )
        assertTrue(ok.ok)
        assertEquals("navigated", ok.result!!.getString("status"))
        assertEquals("https://victorious.test/panel", fakeController.lastNavigatedUrl)

        for (bad in listOf("", "javascript:alert(1)", "file:///etc/hosts", "data:text/html,hi", "intent://x")) {
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_NAVIGATE, JSONObject().put("url", bad)))
            assertFalse("expected reject for $bad", r.ok)
            assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, r.error!!.category)
        }
    }

    @Test
    fun pageScrollAndBackWorkAndValidateParams() {
        val s1 = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_SCROLL, JSONObject().put("direction", "down")))
        assertTrue(s1.ok)
        assertTrue(s1.result!!.getBoolean("scrolled"))

        val s2 = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_SCROLL, JSONObject().put("deltaY", 500)))
        assertTrue(s2.ok)

        val badEmpty = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_SCROLL))
        assertFalse(badEmpty.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, badEmpty.error!!.category)

        val badDir = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_SCROLL, JSONObject().put("direction", "sideways")))
        assertFalse(badDir.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, badDir.error!!.category)

        val badDelta = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_SCROLL, JSONObject().put("deltaY", 99999)))
        assertFalse(badDelta.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, badDelta.error!!.category)

        val b1 = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_BACK))
        assertTrue(b1.ok)
        assertTrue(b1.result!!.getBoolean("navigatedBack"))
    }

    // --- Confirmation-gated click / type / submit ---

    @Test
    fun pageClickEnforcesRequiresConfirmThenExecutesOnce() {
        val first = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_CLICK, JSONObject().put("ref", "el-1")))
        assertFalse(first.ok)
        assertEquals(BridgeErrorCategory.REQUIRES_CONFIRM, first.error!!.category)
        assertEquals(0, fakeController.clickCount)

        val confirmId = first.result!!.getString("confirmId")
        assertTrue(confirmId.startsWith("cfm-"))

        // Calling with confirmId BEFORE owner approves still fails with REQUIRES_CONFIRM.
        val beforeApprove = dispatcher.dispatch(
            req(BridgeProtocol.OP_PAGE_CLICK, JSONObject().put("ref", "el-1").put("confirmId", confirmId)),
        )
        assertFalse(beforeApprove.ok)
        assertEquals(BridgeErrorCategory.REQUIRES_CONFIRM, beforeApprove.error!!.category)
        assertEquals(0, fakeController.clickCount)

        // Owner approves -> retry with wrong ref must fail (fingerprint mismatch).
        assertTrue(PageActionGate.approve(confirmId))
        val wrongRef = dispatcher.dispatch(
            req(BridgeProtocol.OP_PAGE_CLICK, JSONObject().put("ref", "el-2").put("confirmId", confirmId)),
        )
        assertFalse(wrongRef.ok)
        assertEquals(BridgeErrorCategory.REQUIRES_CONFIRM, wrongRef.error!!.category)
        assertEquals(0, fakeController.clickCount)

        // Retry with exact matching ref executes!
        val confirmed = dispatcher.dispatch(
            req(BridgeProtocol.OP_PAGE_CLICK, JSONObject().put("ref", "el-1").put("confirmId", confirmId)),
        )
        assertTrue(confirmed.ok)
        assertTrue(confirmed.result!!.getBoolean("clicked"))
        assertEquals(1, fakeController.clickCount)

        // Replay of same confirmId is rejected.
        val replay = dispatcher.dispatch(
            req(BridgeProtocol.OP_PAGE_CLICK, JSONObject().put("ref", "el-1").put("confirmId", confirmId)),
        )
        assertFalse(replay.ok)
        assertEquals(BridgeErrorCategory.REQUIRES_CONFIRM, replay.error!!.category)
        assertEquals(1, fakeController.clickCount)
    }

    @Test
    fun pageTypeEnforcesConfirmAndValidatesParams() {
        val oversize = dispatcher.dispatch(
            req(
                BridgeProtocol.OP_PAGE_TYPE,
                JSONObject().put("ref", "el-1").put("text", "x".repeat(PageDomScripts.MAX_TYPE_CHARS + 1)),
            ),
        )
        assertFalse(oversize.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, oversize.error!!.category)

        val first = dispatcher.dispatch(
            req(BridgeProtocol.OP_PAGE_TYPE, JSONObject().put("ref", "el-1").put("text", "hello").put("clear", true)),
        )
        assertFalse(first.ok)
        assertEquals(BridgeErrorCategory.REQUIRES_CONFIRM, first.error!!.category)
        val cid = first.result!!.getString("confirmId")
        assertTrue(PageActionGate.approve(cid))

        // Changing text after approval must be rejected by fingerprint check.
        val tampered = dispatcher.dispatch(
            req(
                BridgeProtocol.OP_PAGE_TYPE,
                JSONObject().put("ref", "el-1").put("text", "evil").put("clear", true).put("confirmId", cid),
            ),
        )
        assertFalse(tampered.ok)
        assertEquals(BridgeErrorCategory.REQUIRES_CONFIRM, tampered.error!!.category)

        val ok = dispatcher.dispatch(
            req(
                BridgeProtocol.OP_PAGE_TYPE,
                JSONObject().put("ref", "el-1").put("text", "hello").put("clear", true).put("confirmId", cid),
            ),
        )
        assertTrue(ok.ok)
        assertTrue(ok.result!!.getBoolean("typed"))
        assertEquals(5, ok.result!!.getInt("length"))
    }

    @Test
    fun pageSubmitEnforcesConfirmAndExecutesAfterApproval() {
        val first = dispatcher.dispatch(req(BridgeProtocol.OP_PAGE_SUBMIT, JSONObject().put("ref", "el-1")))
        assertFalse(first.ok)
        assertEquals(BridgeErrorCategory.REQUIRES_CONFIRM, first.error!!.category)
        val cid = first.result!!.getString("confirmId")
        assertTrue(PageActionGate.approve(cid))

        val ok = dispatcher.dispatch(
            req(BridgeProtocol.OP_PAGE_SUBMIT, JSONObject().put("ref", "el-1").put("confirmId", cid)),
        )
        assertTrue(ok.ok)
        assertTrue(ok.result!!.getBoolean("submitted"))
        assertEquals(1, fakeController.submitCount)
    }

    // --- FleetBridgeService end-to-end auth + external-control gating ---

    @Test
    fun fleetBridgeServiceEnforcesExternalControlGateForNewPageOps() {
        val controllerUid = android.os.Process.myUid()
        BridgeRobolectricSupport.installSignedPackage(ctx, ControllerAllowlist.CONTROLLER_PACKAGE, controllerUid, BridgeRobolectricSupport.dcaDebugCert())
        val service = Robolectric.buildService(FleetBridgeService::class.java).create().get()
        val binder = service.onBind(null)
        assertNotNull(binder)
        val messenger = Messenger(binder)

        try {
            val envOff = JSONObject()
                .put("op", BridgeV1.OP_REMOTE_COMMAND)
                .put("requestId", "svc-read-off")
                .put("actionRef", BridgeProtocol.OP_PAGE_READ)
                .put("params", JSONObject())
                .put("nonce", "11112222333344445555666677778888")
                .put("timestampMs", System.currentTimeMillis())
                .toString()

            val respOff = sendAndReceive(messenger, controllerUid, envOff)
            assertFalse(respOff.getBoolean("ok"))
            assertEquals("not_paired", respOff.getJSONObject("error").getString("category"))
            assertEquals("external control is off", respOff.getJSONObject("error").getString("message"))

            // Turn external control ON -> browser.page.read succeeds, browser.page.click returns requires_confirm.
            BridgeSettings.get(ctx).setExternalControlEnabled(true)

            val envRead = JSONObject()
                .put("op", BridgeV1.OP_REMOTE_COMMAND)
                .put("requestId", "svc-read-on")
                .put("actionRef", BridgeProtocol.OP_PAGE_READ)
                .put("params", JSONObject())
                .put("nonce", "22223333444455556666777788889999")
                .put("timestampMs", System.currentTimeMillis())
                .toString()
            val respRead = sendAndReceive(messenger, controllerUid, envRead)
            assertTrue(respRead.toString(), respRead.getBoolean("ok"))
            assertTrue(respRead.getJSONObject("result").getBoolean("untrustedContent"))

            val envClick = JSONObject()
                .put("op", BridgeV1.OP_REMOTE_COMMAND)
                .put("requestId", "svc-click-on")
                .put("actionRef", BridgeProtocol.OP_PAGE_CLICK)
                .put("params", JSONObject().put("ref", "el-1"))
                .put("nonce", "3333444455556666777788889999aaaa")
                .put("timestampMs", System.currentTimeMillis())
                .toString()
            val respClick = sendAndReceive(messenger, controllerUid, envClick)
            assertFalse(respClick.getBoolean("ok"))
            assertEquals("requires_confirm", respClick.getJSONObject("error").getString("category"))
            assertTrue(respClick.getJSONObject("result").getString("confirmId").startsWith("cfm-"))
        } finally {
            service.onDestroy()
        }
    }

    private fun sendAndReceive(serviceMessenger: Messenger, sendingUid: Int, line: String): JSONObject {
        val latch = CountDownLatch(1)
        val out = AtomicReference<String?>(null)
        val replyMessenger = Messenger(
            object : Handler(Looper.getMainLooper()) {
                override fun handleMessage(msg: Message) {
                    out.set(msg.data?.getString(BridgeProtocol.BUNDLE_LINE))
                    latch.countDown()
                }
            },
        )
        val msg = Message.obtain(null, BridgeProtocol.MSG_WHAT_REQUEST).apply {
            this.sendingUid = sendingUid
            this.replyTo = replyMessenger
            this.data = Bundle().apply { putString(BridgeProtocol.BUNDLE_LINE, line) }
        }
        serviceMessenger.send(msg)
        // Pump main looper while waiting for worker thread reply.
        val deadline = System.currentTimeMillis() + 5_000L
        while (latch.count > 0 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            latch.await(25, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
        val raw = out.get()
        assertNotNull("no reply from FleetBridgeService", raw)
        return JSONObject(raw!!)
    }

    private class FakeBrowserPageController : BrowserPageController {
        var lastNavigatedUrl: String? = null
        var clickCount = 0
        var submitCount = 0

        private val tabs = listOf(
            BridgeTabInfo(
                tabId = "tab-1",
                title = "Example App",
                url = "https://example.com/app",
                active = true,
                isPrivate = false,
                loading = false,
                canGoBack = true,
                canGoForward = false,
            ),
            BridgeTabInfo(
                tabId = "tab-priv",
                title = "Secret Private Tab",
                url = "https://secret.private/vault",
                active = false,
                isPrivate = true,
                loading = false,
                canGoBack = false,
                canGoForward = false,
            ),
        )

        override fun listTabs(limit: Int): List<BridgeTabInfo> = tabs.take(limit)
        override fun activeTabId(): String = "tab-1"
        override fun getTab(tabId: String): BridgeTabInfo? = tabs.firstOrNull { it.tabId == tabId }

        override fun readPage(tabId: String, maxChars: Int, maxElements: Int): PageOpOutcome<JSONObject> {
            val raw = JSONObject()
                .put("url", "https://example.com/app")
                .put("title", "Example App")
                .put("visibleText", "Welcome to Example App")
                .put("totalChars", 22)
                .put(
                    "elements",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("ref", "el-1")
                                .put("tag", "button")
                                .put("text", "Continue"),
                        )
                        .put(
                            JSONObject()
                                .put("ref", "el-2")
                                .put("tag", "input")
                                .put("type", "password")
                                .put("label", "Password")
                                .put("text", "leaked-value")
                                .put("placeholder", "Password"),
                        ),
                )
            return PageOpOutcome.Ok(raw)
        }

        override fun navigate(tabId: String, url: String): PageOpOutcome<JSONObject> {
            lastNavigatedUrl = url
            return PageOpOutcome.Ok(JSONObject().put("tabId", tabId).put("url", url).put("status", "navigated"))
        }

        override fun scroll(tabId: String, direction: ScrollDirection?, deltaY: Int?): PageOpOutcome<PageScrollResult> =
            PageOpOutcome.Ok(PageScrollResult(tabId, scrolled = true, scrollY = deltaY ?: 400))

        override fun goBack(tabId: String): PageOpOutcome<PageBackResult> =
            PageOpOutcome.Ok(PageBackResult(tabId, navigatedBack = true, canGoBack = false))

        override fun click(tabId: String, ref: String): PageOpOutcome<PageClickResult> {
            clickCount++
            return PageOpOutcome.Ok(PageClickResult(tabId, ref, "button", "Continue"))
        }

        override fun type(tabId: String, ref: String, text: String, clear: Boolean): PageOpOutcome<PageTypeResult> =
            PageOpOutcome.Ok(PageTypeResult(tabId, ref, text.length))

        override fun submit(tabId: String, ref: String): PageOpOutcome<PageSubmitResult> {
            submitCount++
            return PageOpOutcome.Ok(PageSubmitResult(tabId, ref))
        }
    }
}
