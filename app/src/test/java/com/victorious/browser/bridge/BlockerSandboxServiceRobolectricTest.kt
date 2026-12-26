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
import com.victorious.browser.browser.privacy.PrivacySettings
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Caller identity and external-control gating for the blocker / sandbox bridge ops. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlockerSandboxServiceRobolectricTest {
    private lateinit var controller: ServiceController<FleetBridgeService>
    private lateinit var service: FleetBridgeService
    private lateinit var replyThread: HandlerThread
    private lateinit var replyMessenger: Messenger
    private val replies = CopyOnWriteArrayList<JSONObject>()
    private var nonceCounter = 0
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private val fake = BlockerSandboxBridgeRobolectricTest.FakeSandboxes()

    @Before
    fun setUp() {
        BridgeRobolectricSupport.resetBridgeSettings()
        PageActionGate.reset()
        PrivacySettings.get(ctx).setBlockTrackers(false)
        SandboxBridgeRuntime.access = fake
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
        controller.destroy()
        replyThread.quitSafely()
        SandboxBridgeRuntime.reset()
        PageActionGate.reset()
        PrivacySettings.get(ctx).setBlockTrackers(false)
    }

    private fun send(line: String): JSONObject {
        val before = replies.size
        val msg = Message.obtain(null, BridgeProtocol.MSG_WHAT_REQUEST).apply {
            data = Bundle().apply { putString(BridgeProtocol.BUNDLE_LINE, line) }
            replyTo = replyMessenger
        }
        Messenger(service.onBind(Intent(BridgeProtocol.ACTION))).send(msg)
        val deadline = System.currentTimeMillis() + 10_000
        while (replies.size <= before && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Thread.sleep(50)
        assertTrue("no reply for: $line", replies.size > before)
        return replies[before]
    }

    private fun legacy(op: String, params: JSONObject = JSONObject()) =
        JSONObject().put("id", "L-" + (++nonceCounter)).put("op", op).put("params", params).toString()

    private fun v1Remote(actionRef: String, params: JSONObject = JSONObject()) =
        JSONObject().put("op", BridgeV1.OP_REMOTE_COMMAND).put("requestId", "V-" + nonceCounter)
            .put("nonce", "%032x".format(++nonceCounter)).put("timestampMs", System.currentTimeMillis())
            .put("actionRef", actionRef).put("params", params).toString()

    private fun asController(cert: ByteArray? = BridgeRobolectricSupport.dcaDebugCert()) =
        BridgeRobolectricSupport.installSignedPackage(ctx, ControllerAllowlist.CONTROLLER_PACKAGE, Process.myUid(), cert)

    private fun category(r: JSONObject) = r.getJSONObject("error").getString("category")

    private val ops = BlockerSandboxBridgeRobolectricTest.NEW_OPS

    private fun paramsFor(op: String) = when (op) {
        BridgeProtocol.OP_BLOCKER_SET -> JSONObject().put("enabled", true)
        BridgeProtocol.OP_SANDBOX_OPEN, BridgeProtocol.OP_SANDBOX_DELETE -> JSONObject().put("sandboxId", "work")
        else -> JSONObject()
    }

    @Test
    fun unknownCallerIsRejectedForEveryNewOp() {
        BridgeRobolectricSupport.installSignedPackage(ctx, "com.example.other", Process.myUid(), BridgeRobolectricSupport.dcaDebugCert())
        BridgeSettings.get(ctx).setExternalControlEnabled(true)
        for (op in ops) {
            val r = send(legacy(op, paramsFor(op)))
            assertFalse(op, r.getBoolean("ok"))
            assertEquals(op, "not_paired", category(r))
        }
        assertFalse(PrivacySettings.get(ctx).blockTrackers.value)
        assertTrue(fake.deleted.isEmpty())
    }

    @Test
    fun controllerWithWrongCertIsRejectedForNewOps() {
        asController(BridgeRobolectricSupport.unpinnedCert())
        BridgeSettings.get(ctx).setExternalControlEnabled(true)
        for (op in ops) {
            val r = send(legacy(op, paramsFor(op)))
            assertFalse(op, r.getBoolean("ok"))
            assertEquals(op, "not_paired", category(r))
        }
    }

    @Test
    fun externalControlOffLocksOutNewOpsLegacyAndV1() {
        asController()
        for (op in ops) {
            val l = send(legacy(op, paramsFor(op)))
            assertFalse(op, l.getBoolean("ok"))
            assertEquals(op, "not_paired", category(l))
            val v = send(v1Remote(op, paramsFor(op)))
            assertFalse(op, v.getBoolean("ok"))
            assertEquals(op, "not_paired", category(v))
        }
        assertFalse(PrivacySettings.get(ctx).blockTrackers.value)
        assertEquals(null, PageActionGate.pending.value)
    }

    @Test
    fun pinnedControllerWithExternalControlOnCanUseNewOps() {
        asController()
        BridgeSettings.get(ctx).setExternalControlEnabled(true)

        val set = send(legacy(BridgeProtocol.OP_BLOCKER_SET, JSONObject().put("enabled", true)))
        assertTrue(set.toString(), set.getBoolean("ok"))
        val st = send(v1Remote(BridgeProtocol.OP_BLOCKER_STATUS))
        assertTrue(st.toString(), st.getBoolean("ok"))
        assertTrue(st.getJSONObject("result").getBoolean("enabled"))

        val list = send(v1Remote(BridgeProtocol.OP_SANDBOX_LIST))
        assertTrue(list.toString(), list.getBoolean("ok"))
        assertEquals(2, list.getJSONObject("result").getInt("count"))

        val open = send(legacy(BridgeProtocol.OP_SANDBOX_OPEN, JSONObject().put("sandboxId", "work")))
        assertTrue(open.toString(), open.getBoolean("ok"))

        val del = send(v1Remote(BridgeProtocol.OP_SANDBOX_DELETE, JSONObject().put("sandboxId", "work")))
        assertFalse(del.getBoolean("ok"))
        assertEquals("requires_confirm", category(del))
        assertTrue(fake.deleted.isEmpty())
        val confirmId = del.getJSONObject("result").getString("confirmId")
        assertTrue(PageActionGate.approve(confirmId))
        val done = send(
            legacy(BridgeProtocol.OP_SANDBOX_DELETE, JSONObject().put("sandboxId", "work").put("confirmId", confirmId)),
        )
        assertTrue(done.toString(), done.getBoolean("ok"))
        assertEquals(listOf("work"), fake.deleted)
    }

    @Test
    fun turningExternalControlOffBlocksAnApprovedDelete() {
        asController()
        BridgeSettings.get(ctx).setExternalControlEnabled(true)
        val del = send(legacy(BridgeProtocol.OP_SANDBOX_DELETE, JSONObject().put("sandboxId", "work")))
        val confirmId = del.getJSONObject("result").getString("confirmId")
        assertTrue(PageActionGate.approve(confirmId))
        BridgeSettings.get(ctx).setExternalControlEnabled(false)
        val done = send(
            legacy(BridgeProtocol.OP_SANDBOX_DELETE, JSONObject().put("sandboxId", "work").put("confirmId", confirmId)),
        )
        assertFalse(done.getBoolean("ok"))
        assertEquals("not_paired", category(done))
        assertTrue(fake.deleted.isEmpty())
    }
}
