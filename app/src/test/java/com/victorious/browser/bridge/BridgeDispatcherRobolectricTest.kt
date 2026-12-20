package com.victorious.browser.bridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.victorious.browser.inspect.LocalProxyService
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Victorious Framework: legacy + v1 bridge ops dispatched against a real (Robolectric) Context. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BridgeDispatcherRobolectricTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var dispatcher: BridgeDispatcher

    @Before
    fun setUp() {
        LocalProxyService.stop()
        BridgeRobolectricSupport.resetBridgeSettings()
        dispatcher = BridgeDispatcher(ctx)
    }

    @After
    fun tearDown() {
        LocalProxyService.stop()
    }

    private fun req(op: String, params: JSONObject = JSONObject(), id: String = "r1") =
        BridgeRequest(id = id, op = op, params = params)

    private fun v1(op: String, actionRef: String? = null, params: JSONObject = JSONObject()) =
        EnvelopeV1(
            op = op,
            requestId = "v1-1",
            targetNodeRef = null,
            actionRef = actionRef,
            params = params,
            nonce = "0123456789abcdef0123456789abcdef",
            timestampMs = System.currentTimeMillis(),
            ttlMs = BridgeV1.TTL_DEFAULT_MS,
            destructive = false,
            trigger = JSONObject(),
        )

    @Test
    fun capabilitiesGetReportsProtocolAndNode() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_CAPABILITIES_GET))
        assertTrue(r.ok)
        assertEquals("r1", r.id)
        val res = r.result!!
        assertEquals(1, res.getInt("protocol_major"))
        assertEquals("com.victorious.browser", res.getString("package"))
        assertTrue(BridgeSettings.isValidNodeId(res.getString("node_id")))
        assertTrue(res.getBoolean("proxy_supported"))
        val ops = res.getJSONArray("operations")
        val listed = (0 until ops.length()).map { ops.getString(it) }
        assertEquals(BridgeProtocol.ALL_OPERATIONS, listed)
    }

    @Test
    fun capabilitiesGetRejectsNonEmptyParams() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_CAPABILITIES_GET, JSONObject().put("x", 1)))
        assertFalse(r.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, r.error!!.category)
    }

    @Test
    fun unknownOpIsInvalidParameters() {
        val r = dispatcher.dispatch(req("browser.nope"))
        assertFalse(r.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, r.error!!.category)
    }

    @Test
    fun proxyStatusWhenStoppedReportsNotRunningAndNoCa() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_PROXY_STATUS))
        assertTrue(r.ok)
        val res = r.result!!
        assertFalse(res.getBoolean("running"))
        assertFalse(res.getBoolean("ca_installed"))
    }

    @Test
    fun proxyStatusRejectsNonEmptyParams() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_PROXY_STATUS, JSONObject().put("a", true)))
        assertFalse(r.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, r.error!!.category)
    }

    @Test
    fun proxySetStartsAndStopsProxyAndStatusFollows() {
        val on = dispatcher.dispatch(req(BridgeProtocol.OP_PROXY_SET, JSONObject().put("enabled", true)))
        assertTrue(on.error?.message ?: "", on.ok)
        assertTrue(on.result!!.getBoolean("accepted"))
        assertTrue(on.result!!.getBoolean("enabled"))

        val st = dispatcher.dispatch(req(BridgeProtocol.OP_PROXY_STATUS)).result!!
        assertTrue(st.getBoolean("running"))
        // ca_installed == running && an inspection root is active
        assertTrue(st.getBoolean("ca_installed"))
        assertEquals(LocalProxyService.port, st.getInt("port"))
        assertTrue(LocalProxyService.activeRoot != null)

        val off = dispatcher.dispatch(req(BridgeProtocol.OP_PROXY_SET, JSONObject().put("enabled", false)))
        assertTrue(off.ok)
        assertFalse(off.result!!.getBoolean("enabled"))
        val st2 = dispatcher.dispatch(req(BridgeProtocol.OP_PROXY_STATUS)).result!!
        assertFalse(st2.getBoolean("running"))
        assertFalse(st2.getBoolean("ca_installed"))
    }

    @Test
    fun proxySetRequiresBooleanEnabled() {
        for (p in listOf(JSONObject(), JSONObject().put("enabled", "yes"), JSONObject().put("enabled", 1))) {
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_PROXY_SET, p))
            assertFalse(p.toString(), r.ok)
            assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, r.error!!.category)
        }
        assertFalse(LocalProxyService.isRunning.value)
    }

    @Test
    fun panelListReturnsPanelsArray() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_PANEL_LIST))
        assertTrue(r.ok)
        assertTrue(r.result!!.getJSONArray("panels") != null)
    }

    @Test
    fun panelOpenUnknownPanelIsNotFound() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_PANEL_OPEN, JSONObject().put("panel_id", "no-such-panel")))
        assertFalse(r.ok)
        assertEquals(BridgeErrorCategory.NOT_FOUND, r.error!!.category)
    }

    @Test
    fun openUrlRejectsNonHttpSchemes() {
        for (u in listOf("", "javascript:alert(1)", "file:///etc/hosts", "ftp://example.com")) {
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_OPEN_URL, JSONObject().put("url", u)))
            assertFalse(u, r.ok)
            assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, r.error!!.category)
        }
    }

    @Test
    fun reconSummaryReturnsCountAndEntries() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_RECON_SUMMARY))
        assertTrue(r.ok)
        assertEquals(r.result!!.getJSONArray("entries").length(), r.result!!.getInt("count"))
    }

    @Test
    fun v1CapabilitiesGetReportsProtocolMajor() {
        val r = dispatcher.dispatchV1(v1(BridgeV1.OP_CAPABILITIES_GET))
        assertTrue(r.ok)
        assertEquals("v1-1", r.id)
        assertEquals(1, r.result!!.getInt("protocol_major"))
        assertTrue(BridgeSettings.isValidNodeId(r.result!!.getString("node_id")))
    }

    @Test
    fun v1RemoteCommandRoutesToLegacyOp() {
        val r = dispatcher.dispatchV1(v1(BridgeV1.OP_REMOTE_COMMAND, BridgeProtocol.OP_PROXY_STATUS))
        assertTrue(r.ok)
        assertFalse(r.result!!.getBoolean("running"))
    }

    @Test
    fun v1UnknownOpIsInvalidParameters() {
        val r = dispatcher.dispatchV1(v1("nope.op"))
        assertFalse(r.ok)
        assertEquals(BridgeErrorCategory.INVALID_PARAMETERS, r.error!!.category)
    }
}
