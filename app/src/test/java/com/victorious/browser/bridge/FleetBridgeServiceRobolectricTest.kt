package com.victorious.browser.bridge

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.victorious.browser.inspect.LocalProxyService
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Victorious Framework: end-to-end checks of the bound Messenger bridge gate order:
 * caller identity -> envelope -> v1 ttl/nonce -> external-control switch -> dispatch.
 *
 * Note: under Robolectric a locally delivered Messenger message carries the test process UID as
 * Message.sendingUid, so the "caller" is simulated by mapping Process.myUid() to a package.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FleetBridgeServiceRobolectricTest {
    private lateinit var controller: ServiceController<FleetBridgeService>
    private lateinit var service: FleetBridgeService
    private lateinit var replyThread: HandlerThread
    private lateinit var replyMessenger: Messenger
    private val replies = CopyOnWriteArrayList<JSONObject>()
    private var nonceCounter = 0

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun setUp() {
        LocalProxyService.stop()
        BridgeRobolectricSupport.resetBridgeSettings()
        controller = Robolectric.buildService(FleetBridgeService::class.java).create()
        service = controller.get()
        replyThread = HandlerThread("test-reply").also { it.start() }
        replyMessenger = Messenger(object : Handler(replyThread.looper) {
            override fun handleMessage(msg: Message) {
                replies += JSONObject(msg.data.getString(BridgeProtocol.BUNDLE_LINE).orEmpty())
            }
        })
    }

    @After
    fun tearDown() {
        LocalProxyService.stop()
        controller.destroy()
        replyThread.quitSafely()
    }

    private fun bridge(): Messenger =
        Messenger(service.onBind(Intent(BridgeProtocol.ACTION)))

    private fun send(line: String, what: Int = BridgeProtocol.MSG_WHAT_REQUEST): JSONObject {
        val before = replies.size
        val msg = Message.obtain(null, what).apply {
            data = Bundle().apply { putString(BridgeProtocol.BUNDLE_LINE, line) }
            replyTo = replyMessenger
        }
        bridge().send(msg)
        val deadline = System.currentTimeMillis() + 10_000
        while (replies.size <= before && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        // give the reply handler a moment
        Thread.sleep(50)
        assertTrue("no reply for: $line", replies.size > before)
        return replies[before]
    }

    private fun legacy(op: String, id: String = "L1", params: JSONObject = JSONObject()) =
        JSONObject().put("id", id).put("op", op).put("params", params).toString()

    private fun v1(
        op: String,
        requestId: String = "V1",
        timestampMs: Long = System.currentTimeMillis(),
        ttlMs: Long? = null,
        nonce: String = "%032x".format(++nonceCounter),
        actionRef: String? = null,
        targetNodeRef: String? = null,
    ): String = JSONObject().put("op", op).put("requestId", requestId).put("nonce", nonce)
        .put("timestampMs", timestampMs).put("params", JSONObject())
        .apply {
            if (ttlMs != null) put("ttlMs", ttlMs)
            if (actionRef != null) put("actionRef", actionRef)
            if (targetNodeRef != null) put("targetNodeRef", targetNodeRef)
        }.toString()

    private fun asController(cert: ByteArray? = BridgeRobolectricSupport.dcaDebugCert()) =
        BridgeRobolectricSupport.installSignedPackage(ctx, ControllerAllowlist.CONTROLLER_PACKAGE, Process.myUid(), cert)

    private fun enableExternalControl() = BridgeSettings.get(ctx).setExternalControlEnabled(true)

    private fun category(r: JSONObject) = r.getJSONObject("error").getString("category")
    private fun message(r: JSONObject) = r.getJSONObject("error").getString("message")

    @Test
    fun bindWithUnexpectedActionIsRefused() {
        assertNull(service.onBind(Intent("com.example.OTHER")))
    }

    @Test
    fun externalControlIsOffByDefault() {
        assertFalse(BridgeSettings.get(ctx).isExternalControlEnabled())
    }

    @Test
    fun unknownCallerIsRejectedAsNotPaired() {
        // The test process maps to com.victorious.browser by default: not the controller.
        val r = send(legacy(BridgeProtocol.OP_PROXY_STATUS))
        assertEquals("L1", r.getString("id"))
        assertFalse(r.getBoolean("ok"))
        assertEquals("not_paired", category(r))
        assertTrue(message(r), message(r).contains("caller not allowlisted"))
    }

    @Test
    fun controllerWithWrongCertIsRejectedEvenWhenExternalControlOn() {
        asController(BridgeRobolectricSupport.unpinnedCert())
        enableExternalControl()
        val r = send(legacy(BridgeProtocol.OP_PROXY_STATUS))
        assertFalse(r.getBoolean("ok"))
        assertEquals("not_paired", category(r))
        assertTrue(message(r), message(r).contains("signing cert not pinned"))
    }

    @Test
    fun debugSuffixPackageWithPinnedCertIsRejected() {
        BridgeRobolectricSupport.installSignedPackage(
            ctx, "ai.droidcommand.app.debug", Process.myUid(), BridgeRobolectricSupport.dcaDebugCert(),
        )
        enableExternalControl()
        val r = send(v1(BridgeV1.OP_CAPABILITIES_GET))
        assertFalse(r.getBoolean("ok"))
        assertEquals("not_paired", category(r))
    }

    @Test
    fun identityGateRunsBeforeExternalControlGate() {
        val r = send(legacy(BridgeProtocol.OP_CAPABILITIES_GET))
        assertTrue(message(r), message(r).contains("caller not allowlisted"))
    }

    @Test
    fun legacyOpRejectedWhileExternalControlOff() {
        asController()
        val r = send(legacy(BridgeProtocol.OP_PROXY_STATUS))
        assertFalse(r.getBoolean("ok"))
        assertEquals("not_paired", category(r))
        assertEquals("external control is off", message(r))
    }

    @Test
    fun legacyProxyStatusWorksForPinnedControllerWhenExternalControlOn() {
        asController()
        enableExternalControl()
        val r = send(legacy(BridgeProtocol.OP_PROXY_STATUS))
        assertTrue(r.toString(), r.getBoolean("ok"))
        val res = r.getJSONObject("result")
        assertFalse(res.getBoolean("running"))
        assertFalse(res.getBoolean("ca_installed"))
    }

    @Test
    fun legacyCapabilitiesGetReportsProtocolMajorOne() {
        asController()
        enableExternalControl()
        val r = send(legacy(BridgeProtocol.OP_CAPABILITIES_GET))
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(1, r.getJSONObject("result").getInt("protocol_major"))
    }

    @Test
    fun legacyProxySetTogglesProxyAndStatusReflectsCa() {
        asController()
        enableExternalControl()
        val on = send(legacy(BridgeProtocol.OP_PROXY_SET, "P1", JSONObject().put("enabled", true)))
        assertTrue(on.toString(), on.getBoolean("ok"))
        val st = send(legacy(BridgeProtocol.OP_PROXY_STATUS, "P2")).getJSONObject("result")
        assertTrue(st.getBoolean("running"))
        assertTrue(st.getBoolean("ca_installed"))
        val off = send(legacy(BridgeProtocol.OP_PROXY_SET, "P3", JSONObject().put("enabled", false)))
        assertTrue(off.toString(), off.getBoolean("ok"))
        val st2 = send(legacy(BridgeProtocol.OP_PROXY_STATUS, "P4")).getJSONObject("result")
        assertFalse(st2.getBoolean("running"))
        assertFalse(st2.getBoolean("ca_installed"))
    }

    @Test
    fun v1CapabilitiesGetAllowedForPinnedControllerWhileExternalControlOff() {
        asController()
        val r = send(v1(BridgeV1.OP_CAPABILITIES_GET, "CAP"))
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals("CAP", r.getString("id"))
        assertEquals(1, r.getJSONObject("result").getInt("protocol_major"))
    }

    @Test
    fun v1RemoteCommandRejectedWhileExternalControlOff() {
        asController()
        val r = send(v1(BridgeV1.OP_REMOTE_COMMAND, actionRef = BridgeProtocol.OP_PROXY_STATUS))
        assertFalse(r.getBoolean("ok"))
        assertEquals("not_paired", category(r))
        assertEquals("external control is off", message(r))
    }

    @Test
    fun v1RemoteCommandWorksWhenExternalControlOn() {
        asController()
        enableExternalControl()
        val r = send(v1(BridgeV1.OP_REMOTE_COMMAND, actionRef = BridgeProtocol.OP_PROXY_STATUS))
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertFalse(r.getJSONObject("result").getBoolean("running"))
    }

    @Test
    fun v1ExpiredRequestIsRejected() {
        asController()
        val r = send(v1(BridgeV1.OP_CAPABILITIES_GET, timestampMs = System.currentTimeMillis() - 600_000, ttlMs = 1_000))
        assertFalse(r.getBoolean("ok"))
        assertEquals("invalid_parameters", category(r))
        assertEquals("request expired", message(r))
    }

    @Test
    fun v1NonceReplayIsRejected() {
        asController()
        val nonce = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa01"
        val first = send(v1(BridgeV1.OP_CAPABILITIES_GET, nonce = nonce))
        assertTrue(first.toString(), first.getBoolean("ok"))
        val second = send(v1(BridgeV1.OP_CAPABILITIES_GET, nonce = nonce))
        assertFalse(second.getBoolean("ok"))
        assertEquals("invalid_parameters", category(second))
        assertEquals("nonce replay or expired", message(second))
    }

    @Test
    fun v1MalformedNonceIsRejected() {
        asController()
        val r = send(v1(BridgeV1.OP_CAPABILITIES_GET, nonce = "not-hex"))
        assertFalse(r.getBoolean("ok"))
        assertEquals("invalid_parameters", category(r))
    }

    @Test
    fun v1TargetNodeMismatchIsNotFound() {
        asController()
        val r = send(v1(BridgeV1.OP_CAPABILITIES_GET, targetNodeRef = "browser-" + "0".repeat(32)))
        assertFalse(r.getBoolean("ok"))
        assertEquals("not_found", category(r))
    }

    @Test
    fun emptyRequestLineIsInvalidParameters() {
        asController()
        val r = send("")
        assertFalse(r.getBoolean("ok"))
        assertEquals("invalid_parameters", category(r))
    }

    @Test
    fun malformedJsonIsInvalidParameters() {
        asController()
        enableExternalControl()
        val r = send("{not json")
        assertFalse(r.getBoolean("ok"))
        assertEquals("invalid_parameters", category(r))
    }
}
