package com.victorious.browser.bridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.victorious.browser.browser.privacy.PrivacySettings
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric tests for the additive blocker and sandbox bridge ops. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlockerSandboxBridgeRobolectricTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var dispatcher: BridgeDispatcher
    private lateinit var fake: FakeSandboxes

    class FakeSandboxes(
        var supported: Boolean = true,
        val names: MutableList<String> = mutableListOf("work", "personal"),
        var deleteSucceeds: Boolean = true,
    ) : SandboxBridgeAccess {
        val deleted = mutableListOf<String>()
        override fun isSupported(): Boolean = supported
        override fun list(): List<String> = names.toList()
        override fun delete(name: String): Boolean {
            if (!deleteSucceeds || name !in names) return false
            names.remove(name)
            deleted += name
            return true
        }
    }

    @Before
    fun setUp() {
        BridgeRobolectricSupport.resetBridgeSettings()
        PageActionGate.reset()
        PrivacySettings.get(ctx).setBlockTrackers(false)
        dispatcher = BridgeDispatcher(ctx)
        fake = FakeSandboxes()
        SandboxBridgeRuntime.access = fake
    }

    @After
    fun tearDown() {
        SandboxBridgeRuntime.reset()
        PageActionGate.reset()
        PrivacySettings.get(ctx).setBlockTrackers(false)
    }

    private fun req(op: String, params: JSONObject = JSONObject(), id: String = "b1") =
        BridgeRequest(id = id, op = op, params = params)

    private fun v1(actionRef: String, params: JSONObject = JSONObject()) =
        EnvelopeV1(
            op = BridgeV1.OP_REMOTE_COMMAND,
            requestId = "v1-b1",
            targetNodeRef = null,
            actionRef = actionRef,
            params = params,
            nonce = "abcdef0123456789abcdef0123456789",
            timestampMs = System.currentTimeMillis(),
            ttlMs = BridgeV1.TTL_DEFAULT_MS,
            destructive = false,
            trigger = JSONObject(),
        )

    private fun category(r: BridgeResponse) = r.error!!.category.wire

    private fun specs(res: JSONObject): Map<String, JSONObject> {
        val arr = res.getJSONArray("browser_operations")
        return (0 until arr.length()).map { arr.getJSONObject(it) }.associateBy { it.getString("op") }
    }

    private fun strings(res: JSONObject, key: String): List<String> {
        val arr = res.getJSONArray(key)
        return (0 until arr.length()).map { arr.getString(it) }
    }

    // --- Capabilities ---

    @Test
    fun legacyCapabilitiesAdvertiseBlockerAndSandboxOps() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_CAPABILITIES_GET))
        assertTrue(r.ok)
        val ops = strings(r.result!!, "operations")
        val s = specs(r.result!!)
        for (op in NEW_OPS) {
            assertTrue(op, op in ops)
            assertTrue(op, op in s)
        }
        assertEquals("read", s[BridgeProtocol.OP_BLOCKER_STATUS]!!.getString("kind"))
        assertEquals("action", s[BridgeProtocol.OP_BLOCKER_SET]!!.getString("kind"))
        assertFalse(s[BridgeProtocol.OP_BLOCKER_SET]!!.getBoolean("requiresConfirm"))
        assertEquals("navigate", s[BridgeProtocol.OP_SANDBOX_OPEN]!!.getString("kind"))
        assertFalse(s[BridgeProtocol.OP_SANDBOX_OPEN]!!.getBoolean("requiresConfirm"))
        assertTrue(s[BridgeProtocol.OP_SANDBOX_DELETE]!!.getBoolean("requiresConfirm"))
        assertEquals(BridgeProtocol.ALL_OPERATIONS.size, s.size)
    }

    @Test
    fun v1CapabilitiesAdvertiseBlockerAndSandboxOpsAsActionRefs() {
        val env = v1("").copy(op = BridgeV1.OP_CAPABILITIES_GET, actionRef = null)
        val r = dispatcher.dispatchV1(env)
        assertTrue(r.ok)
        val refs = strings(r.result!!, "action_refs")
        val s = specs(r.result!!)
        for (op in NEW_OPS) {
            assertTrue(op, op in refs)
            assertTrue(op, op in BridgeV1.ACTION_REFS)
            assertTrue(op, op in s)
        }
    }

    @Test
    fun v1RemoteCommandReachesNewOps() {
        val r = dispatcher.dispatchV1(v1(BridgeProtocol.OP_BLOCKER_STATUS))
        assertTrue(r.toString(), r.ok)
        assertFalse(r.result!!.getBoolean("enabled"))
        val l = dispatcher.dispatchV1(v1(BridgeProtocol.OP_SANDBOX_LIST))
        assertTrue(l.toString(), l.ok)
        assertEquals(2, l.result!!.getInt("count"))
    }

    // --- Blocker ---

    @Test
    fun blockerStatusReportsEnabledStatsRulesAndAllowlistCount() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_BLOCKER_STATUS))
        assertTrue(r.toString(), r.ok)
        val res = r.result!!
        assertFalse(res.getBoolean("enabled"))
        val stats = res.getJSONObject("stats")
        assertTrue(stats.has("sessionBlocked"))
        assertTrue(stats.has("blockedOnTrackedPages"))
        assertTrue(stats.has("observedOnTrackedPages"))
        val rules = res.getJSONObject("rules")
        assertTrue(rules.getInt("bundledHosts") > 0)
        assertTrue(rules.getBoolean("thirdPartyOnly"))
        assertEquals(5, rules.getJSONObject("bundledByCategory").length())
        assertTrue(res.has("allowlistCount"))
        // No allowlisted host names or tracker URLs leak.
        assertFalse(res.has("allowlist"))
    }

    @Test
    fun blockerStatusRejectsParameters() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_BLOCKER_STATUS, JSONObject().put("x", 1)))
        assertFalse(r.ok)
        assertEquals("invalid_parameters", category(r))
    }

    @Test
    fun blockerSetTogglesAndPersistsAcrossCalls() {
        val on = dispatcher.dispatch(req(BridgeProtocol.OP_BLOCKER_SET, JSONObject().put("enabled", true)))
        assertTrue(on.toString(), on.ok)
        assertTrue(on.result!!.getBoolean("accepted"))
        assertTrue(on.result!!.getBoolean("enabled"))
        assertTrue(PrivacySettings.get(ctx).blockTrackers.value)

        val st = dispatcher.dispatch(req(BridgeProtocol.OP_BLOCKER_STATUS))
        assertTrue(st.result!!.getBoolean("enabled"))

        val off = dispatcher.dispatch(req(BridgeProtocol.OP_BLOCKER_SET, JSONObject().put("enabled", false)))
        assertTrue(off.ok)
        assertFalse(off.result!!.getBoolean("enabled"))
        assertFalse(dispatcher.dispatch(req(BridgeProtocol.OP_BLOCKER_STATUS)).result!!.getBoolean("enabled"))
    }

    @Test
    fun blockerSetRejectsMissingOrBadEnabled() {
        for (p in listOf(
            JSONObject(),
            JSONObject().put("enabled", "true"),
            JSONObject().put("enabled", 1),
            JSONObject().put("enabled", JSONObject.NULL),
            JSONObject().put("enabled", true).put("extra", 1),
        )) {
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_BLOCKER_SET, p))
            assertFalse(p.toString(), r.ok)
            assertEquals(p.toString(), "invalid_parameters", category(r))
        }
        assertFalse(PrivacySettings.get(ctx).blockTrackers.value)
    }

    // --- Sandbox list ---

    @Test
    fun sandboxListReturnsBoundedMetadataWithoutInternalProfiles() {
        fake.names += listOf("incognito", "embed-viewer", "Default")
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_LIST))
        assertTrue(r.toString(), r.ok)
        val res = r.result!!
        assertTrue(res.getBoolean("supported"))
        assertEquals(2, res.getInt("count"))
        val arr = res.getJSONArray("sandboxes")
        val ids = (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }
        assertEquals(listOf("personal", "work"), ids)
        val first = arr.getJSONObject(0)
        assertEquals("isolated_profile", first.getString("storagePolicy"))
        assertTrue(first.getBoolean("isolated"))
        assertFalse(first.has("cookies"))
        assertFalse(first.has("url"))
    }

    @Test
    fun sandboxListIsCapped() {
        fake.names.clear()
        repeat(BridgeProtocol.MAX_SANDBOXES_LISTED + 5) { fake.names += "s$it" }
        val res = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_LIST)).result!!
        assertEquals(BridgeProtocol.MAX_SANDBOXES_LISTED, res.getInt("count"))
        assertEquals(BridgeProtocol.MAX_SANDBOXES_LISTED + 5, res.getInt("total"))
        assertTrue(res.getBoolean("truncated"))
    }

    @Test
    fun sandboxListWhenUnsupportedIsEmpty() {
        fake.supported = false
        val res = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_LIST)).result!!
        assertFalse(res.getBoolean("supported"))
        assertEquals(0, res.getInt("count"))
    }

    @Test
    fun sandboxListRejectsParameters() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_LIST, JSONObject().put("limit", 1)))
        assertFalse(r.ok)
        assertEquals("invalid_parameters", category(r))
    }

    // --- Sandbox open ---

    @Test
    fun sandboxOpenAcceptsKnownSandboxAndHttpUrl() {
        val r = dispatcher.dispatch(
            req(BridgeProtocol.OP_SANDBOX_OPEN, JSONObject().put("sandboxId", "work").put("url", "https://example.org/a")),
        )
        assertTrue(r.toString(), r.ok)
        assertEquals("opened", r.result!!.getString("status"))
        assertEquals("work", r.result!!.getString("sandboxId"))
        assertEquals("https://example.org/a", r.result!!.getString("url"))
    }

    @Test
    fun sandboxOpenDefaultsUrlWhenOmitted() {
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_OPEN, JSONObject().put("sandboxId", "personal")))
        assertTrue(r.toString(), r.ok)
        assertEquals(BridgeDispatcher.DEFAULT_SANDBOX_URL, r.result!!.getString("url"))
    }

    @Test
    fun sandboxOpenRejectsBadSchemesAndBadIds() {
        val bad = listOf(
            JSONObject().put("sandboxId", "work").put("url", "javascript:alert(1)"),
            JSONObject().put("sandboxId", "work").put("url", "file:///etc/hosts"),
            JSONObject().put("sandboxId", "work").put("url", "intent://x"),
            JSONObject().put("sandboxId", "work").put("url", 5),
            JSONObject().put("sandboxId", "bad name!"),
            JSONObject().put("sandboxId", 7),
            JSONObject(),
            JSONObject().put("sandboxId", "work").put("extra", true),
        )
        for (p in bad) {
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_OPEN, p))
            assertFalse(p.toString(), r.ok)
            assertEquals(p.toString(), "invalid_parameters", category(r))
        }
    }

    @Test
    fun sandboxOpenUnknownOrInternalSandboxIsNotFound() {
        for (id in listOf("missing")) {
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_OPEN, JSONObject().put("sandboxId", id)))
            assertFalse(r.ok)
            assertEquals("not_found", category(r))
        }
        for (id in listOf("incognito", "embed-viewer", "Default")) {
            fake.names += id
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_OPEN, JSONObject().put("sandboxId", id)))
            assertFalse(id, r.ok)
            assertEquals(id, "invalid_parameters", category(r))
        }
    }

    @Test
    fun sandboxOpenWhenUnsupportedIsNotFound() {
        fake.supported = false
        val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_OPEN, JSONObject().put("sandboxId", "work")))
        assertFalse(r.ok)
        assertEquals("not_found", category(r))
    }

    // --- Sandbox delete (destructive, owner-confirmed) ---

    private fun requestDelete(id: String = "work", confirmId: String? = null): BridgeResponse {
        val p = JSONObject().put("sandboxId", id)
        if (confirmId != null) p.put("confirmId", confirmId)
        return dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_DELETE, p))
    }

    @Test
    fun sandboxDeleteWithoutConfirmRequiresConfirmAndDeletesNothing() {
        val r = requestDelete()
        assertFalse(r.ok)
        assertEquals("requires_confirm", category(r))
        val meta = r.result!!
        assertTrue(meta.getString("confirmId").startsWith("cfm-"))
        assertEquals(BridgeProtocol.OP_SANDBOX_DELETE, meta.getString("op"))
        assertEquals("work", meta.getString("sandboxId"))
        assertTrue(meta.getLong("expiresAtMs") > System.currentTimeMillis())
        assertTrue(fake.deleted.isEmpty())
        assertEquals(meta.getString("confirmId"), PageActionGate.pending.value!!.confirmId)
    }

    @Test
    fun sandboxDeleteBeforeApprovalStaysRequiresConfirm() {
        val id = requestDelete().result!!.getString("confirmId")
        val r = requestDelete(confirmId = id)
        assertFalse(r.ok)
        assertEquals("requires_confirm", category(r))
        assertTrue(fake.deleted.isEmpty())
    }

    @Test
    fun sandboxDeleteAfterApprovalDeletesOnce() {
        val id = requestDelete().result!!.getString("confirmId")
        assertTrue(PageActionGate.approve(id))
        val r = requestDelete(confirmId = id)
        assertTrue(r.toString(), r.ok)
        assertTrue(r.result!!.getBoolean("deleted"))
        assertEquals(listOf("work"), fake.deleted)

        fake.names += "work"
        val again = requestDelete(confirmId = id)
        assertFalse(again.ok)
        assertEquals("requires_confirm", category(again))
        assertEquals(listOf("work"), fake.deleted)
    }

    @Test
    fun sandboxDeleteAfterRejectIsRefused() {
        val id = requestDelete().result!!.getString("confirmId")
        assertTrue(PageActionGate.reject(id))
        val r = requestDelete(confirmId = id)
        assertFalse(r.ok)
        assertEquals("requires_confirm", category(r))
        assertTrue(fake.deleted.isEmpty())
    }

    @Test
    fun sandboxDeleteApprovalIsBoundToTheSameSandbox() {
        val id = requestDelete("work").result!!.getString("confirmId")
        assertTrue(PageActionGate.approve(id))
        val other = requestDelete("personal", confirmId = id)
        assertFalse(other.ok)
        assertEquals("requires_confirm", category(other))
        assertTrue(fake.deleted.isEmpty())
    }

    @Test
    fun sandboxDeleteApprovalExpires() {
        var now = 1_000_000L
        PageActionGate.clock = { now }
        val id = requestDelete().result!!.getString("confirmId")
        assertTrue(PageActionGate.approve(id))
        now += PageActionGate.CONFIRM_TTL_MS + 1
        val r = requestDelete(confirmId = id)
        assertFalse(r.ok)
        assertEquals("requires_confirm", category(r))
        assertTrue(fake.deleted.isEmpty())
    }

    @Test
    fun sandboxDeleteApprovalFromPageActionCannotBeReused() {
        val fp = PageActionGate.computeFingerprint(BridgeProtocol.OP_PAGE_CLICK, "tab-1", "el-1")
        val pending = PageActionGate.requestConfirmation(BridgeProtocol.OP_PAGE_CLICK, "tab-1", "", "", fp)
        PageActionGate.approve(pending.confirmId)
        val r = requestDelete(confirmId = pending.confirmId)
        assertFalse(r.ok)
        assertEquals("requires_confirm", category(r))
        assertTrue(fake.deleted.isEmpty())
    }

    @Test
    fun sandboxDeleteUnknownSandboxIsNotFoundWithoutPrompt() {
        val r = requestDelete("missing")
        assertFalse(r.ok)
        assertEquals("not_found", category(r))
        assertEquals(null, PageActionGate.pending.value)
    }

    @Test
    fun sandboxDeleteValidatesParams() {
        for (p in listOf(
            JSONObject(),
            JSONObject().put("sandboxId", "bad id"),
            JSONObject().put("sandboxId", "work").put("confirmId", ""),
            JSONObject().put("sandboxId", "work").put("confirmId", 3),
            JSONObject().put("sandboxId", "work").put("force", true),
        )) {
            val r = dispatcher.dispatch(req(BridgeProtocol.OP_SANDBOX_DELETE, p))
            assertFalse(p.toString(), r.ok)
            assertEquals(p.toString(), "invalid_parameters", category(r))
        }
        assertTrue(fake.deleted.isEmpty())
    }

    @Test
    fun sandboxDeleteFailureAfterApprovalIsReported() {
        fake.deleteSucceeds = false
        val id = requestDelete().result!!.getString("confirmId")
        PageActionGate.approve(id)
        val r = requestDelete(confirmId = id)
        assertFalse(r.ok)
        assertEquals("internal", category(r))
        assertNotEquals(0, fake.names.size)
    }

    @Test
    fun internalProfilesCannotBeDeleted() {
        fake.names += "incognito"
        val r = requestDelete("incognito")
        assertFalse(r.ok)
        assertEquals("invalid_parameters", category(r))
        assertTrue(fake.deleted.isEmpty())
    }

    companion object {
        val NEW_OPS = listOf(
            BridgeProtocol.OP_BLOCKER_STATUS,
            BridgeProtocol.OP_BLOCKER_SET,
            BridgeProtocol.OP_SANDBOX_LIST,
            BridgeProtocol.OP_SANDBOX_OPEN,
            BridgeProtocol.OP_SANDBOX_DELETE,
        )
    }
}
