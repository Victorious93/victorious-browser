package com.victorious.browser.bridge

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.victorious.browser.MainActivity
import com.victorious.browser.browser.privacy.PrivacySettings
import com.victorious.browser.browser.privacy.PrivacyStats
import com.victorious.browser.browser.privacy.TrackerCategory
import com.victorious.browser.browser.privacy.TrackerList
import com.victorious.browser.inspect.CaptureStore
import com.victorious.browser.inspect.LocalProxyService
import com.victorious.browser.panels.PanelStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Dispatches bridge ops after identity + external-control checks have passed.
 * Wires panel ops to [PanelStore], recon to [CaptureStore], proxy to [LocalProxyService].
 * Also handles frozen remote-control envelope v1 ops ([dispatchV1]).
 */
class BridgeDispatcher(private val context: Context) {
    private val settings = BridgeSettings.get(context)

    fun dispatch(req: BridgeRequest): BridgeResponse {
        BridgeCodec.requireEmptyParams(req)?.let { return it }
        return try {
            when (req.op) {
                BridgeProtocol.OP_CAPABILITIES_GET -> capabilities(req)
                BridgeProtocol.OP_OPEN_URL -> openUrl(req)
                BridgeProtocol.OP_PANEL_LIST -> panelList(req)
                BridgeProtocol.OP_PANEL_OPEN -> panelOpen(req)
                BridgeProtocol.OP_RECON_SUMMARY -> reconSummary(req)
                BridgeProtocol.OP_PROXY_SET -> proxySet(req)
                BridgeProtocol.OP_PROXY_STATUS -> proxyStatus(req)
                BridgeProtocol.OP_TAB_LIST -> tabList(req)
                BridgeProtocol.OP_PAGE_READ -> pageRead(req)
                BridgeProtocol.OP_PAGE_NAVIGATE -> pageNavigate(req)
                BridgeProtocol.OP_PAGE_SCROLL -> pageScroll(req)
                BridgeProtocol.OP_PAGE_BACK -> pageBack(req)
                BridgeProtocol.OP_PAGE_CLICK -> pageClick(req)
                BridgeProtocol.OP_PAGE_TYPE -> pageType(req)
                BridgeProtocol.OP_PAGE_SUBMIT -> pageSubmit(req)
                BridgeProtocol.OP_BLOCKER_STATUS -> blockerStatus(req)
                BridgeProtocol.OP_BLOCKER_SET -> blockerSet(req)
                BridgeProtocol.OP_SANDBOX_LIST -> sandboxList(req)
                BridgeProtocol.OP_SANDBOX_OPEN -> sandboxOpen(req)
                BridgeProtocol.OP_SANDBOX_DELETE -> sandboxDelete(req)
                else -> BridgeCodec.err(
                    req.id,
                    BridgeErrorCategory.INVALID_PARAMETERS,
                    "unknown op: ${req.op}",
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "dispatch ${req.op}", t)
            BridgeCodec.err(req.id, BridgeErrorCategory.INTERNAL, t.message ?: "internal error")
        }
    }

    fun dispatchV1(env: EnvelopeV1): BridgeResponse {
        return try {
            when (env.op) {
                BridgeV1.OP_CAPABILITIES_GET -> v1Capabilities(env)
                BridgeV1.OP_REMOTE_COMMAND -> v1RemoteCommand(env)
                BridgeV1.OP_MACRO_STEP -> v1MacroStep(env)
                BridgeV1.OP_MACRO_RUN -> v1MacroRun(env)
                BridgeV1.OP_NODE_STATUS_GET -> v1NodeStatus(env)
                BridgeV1.OP_CONFIG_EXPORT -> v1ConfigExport(env)
                BridgeV1.OP_CONFIG_IMPORT -> v1ConfigImport(env)
                else -> BridgeCodec.err(
                    env.requestId,
                    BridgeErrorCategory.INVALID_PARAMETERS,
                    "unknown op: ${env.op}",
                )
            }
        } catch (t: V1Invalid) {
            BridgeCodec.err(
                env.requestId,
                BridgeErrorCategory.INVALID_PARAMETERS,
                t.message ?: "invalid_parameters",
            )
        } catch (t: Throwable) {
            Log.e(TAG, "dispatchV1 ${env.op}", t)
            BridgeCodec.err(env.requestId, BridgeErrorCategory.INTERNAL, t.message ?: "internal error")
        }
    }

    private fun v1Capabilities(env: EnvelopeV1): BridgeResponse {
        val result = JSONObject()
            .put("protocol_major", BridgeProtocol.BRIDGE_PROTOCOL_MAJOR)
            .put("protocol_minor", BridgeProtocol.BRIDGE_PROTOCOL_MINOR)
            .put("package", context.packageName)
            .put("node_id", settings.nodeId)
            .put("operations", CapabilitiesRegistry.toJson())
            .put("action_refs", JSONArray(BridgeProtocol.ALL_OPERATIONS))
            .put("browser_operations", BridgeProtocol.browserOperationsJson())
            .put("page_control_limits", BridgeProtocol.pageControlLimitsJson())
            .put("proxy_supported", true)
        return BridgeCodec.ok(env.requestId, result)
    }

    private fun v1RemoteCommand(env: EnvelopeV1): BridgeResponse {
        val actionRef = env.actionRef
            ?: return BridgeCodec.err(
                env.requestId,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "actionRef required",
            )
        val inner = BridgeRequest(id = env.requestId, op = actionRef, params = env.params)
        return dispatch(inner)
    }

    private fun v1MacroStep(env: EnvelopeV1): BridgeResponse {
        val actionRef = env.actionRef
            ?: return BridgeCodec.err(
                env.requestId,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "actionRef required",
            )
        val stepResult = dispatch(
            BridgeRequest(id = env.requestId, op = actionRef, params = env.params),
        )
        val result = JSONObject()
            .put("macroId", env.macroId)
            .put("stepIndex", env.stepIndex)
            .put("actionRef", actionRef)
            .put("ok", stepResult.ok)
        if (stepResult.result != null) result.put("result", stepResult.result)
        if (stepResult.error != null) {
            result.put(
                "error",
                JSONObject()
                    .put("category", stepResult.error.category.wire)
                    .put("message", stepResult.error.message),
            )
        }
        return if (stepResult.ok) {
            BridgeCodec.ok(env.requestId, result)
        } else {
            // Surface step failure; onError is informational for single-step.
            BridgeResponse(
                id = env.requestId,
                ok = false,
                result = result,
                error = stepResult.error,
            )
        }
    }

    private fun v1MacroRun(env: EnvelopeV1): BridgeResponse {
        val steps = env.steps.orEmpty()
        val onError = env.onError ?: OnErrorPolicy.ABORT
        val stepResults = JSONArray()
        if (env.dryRun) {
            // Validate only — do not execute.
            steps.forEachIndexed { i, s ->
                stepResults.put(
                    JSONObject()
                        .put("index", i)
                        .put("actionRef", s.actionRef)
                        .put("ok", true)
                        .put("dryRun", true),
                )
            }
            return BridgeCodec.ok(
                env.requestId,
                JSONObject()
                    .put("macroId", env.macroId)
                    .put("dryRun", true)
                    .put("count", steps.size)
                    .put("steps", stepResults),
            )
        }
        var aborted = false
        steps.forEachIndexed { i, s ->
            if (aborted) {
                stepResults.put(
                    JSONObject()
                        .put("index", i)
                        .put("actionRef", s.actionRef)
                        .put("ok", false)
                        .put("skipped", true),
                )
                return@forEachIndexed
            }
            val r = dispatch(BridgeRequest(id = "${env.requestId}#$i", op = s.actionRef, params = s.params))
            val entry = JSONObject()
                .put("index", i)
                .put("actionRef", s.actionRef)
                .put("ok", r.ok)
            if (r.error != null) {
                entry.put(
                    "error",
                    JSONObject()
                        .put("category", r.error.category.wire)
                        .put("message", r.error.message),
                )
            }
            stepResults.put(entry)
            if (!r.ok && onError == OnErrorPolicy.ABORT) {
                aborted = true
            }
        }
        val allOk = (0 until stepResults.length()).all { stepResults.getJSONObject(it).optBoolean("ok") }
        val result = JSONObject()
            .put("macroId", env.macroId)
            .put("dryRun", false)
            .put("count", steps.size)
            .put("aborted", aborted)
            .put("steps", stepResults)
        return if (allOk) {
            BridgeCodec.ok(env.requestId, result)
        } else {
            BridgeCodec.err(
                env.requestId,
                BridgeErrorCategory.INTERNAL,
                if (aborted) "macro aborted on step error" else "macro completed with errors",
            ).copy(result = result)
        }
    }

    private fun v1NodeStatus(env: EnvelopeV1): BridgeResponse {
        val proxyRunning = LocalProxyService.isRunning.value
        val browserState = if (proxyRunning) "proxy_on" else "idle"
        val healthState = "ok"
        val domains = listOf(
            StatusDomain(
                name = "browser",
                state = browserState,
                detail = NodeStatusBuilder.sanitizeDetail(
                    "webview ready; proxy=${if (proxyRunning) "on" else "off"}",
                ),
            ),
            StatusDomain(
                name = "node_health",
                state = healthState,
                detail = NodeStatusBuilder.sanitizeDetail("bridge major=1 minor=1"),
            ),
        )
        val snap = NodeStatusBuilder.snapshot(
            nodeId = settings.nodeId,
            packageName = context.packageName,
            connectionClass = "EXTERNAL_NODE",
            updatedAtMs = System.currentTimeMillis(),
            domains = domains,
        )
        return BridgeCodec.ok(env.requestId, snap)
    }

    private fun v1ConfigExport(env: EnvelopeV1): BridgeResponse {
        // Refuse secret includes if caller asked for them.
        val include = mutableListOf<String>()
        val arr = env.params.optJSONArray("include")
        if (arr != null) {
            for (i in 0 until arr.length()) include.add(arr.optString(i))
        }
        ConfigBackup.refuseIfSecretRequested(include)?.let { reason ->
            return BridgeCodec.err(env.requestId, BridgeErrorCategory.INVALID_PARAMETERS, reason)
        }
        // Also refuse if params ask for cookies/passwords/certs explicitly.
        for (key in listOf("cookies", "passwords", "certs", "credentials", "proxy_credentials")) {
            if (env.params.has(key) && env.params.optBoolean(key, false)) {
                return BridgeCodec.err(
                    env.requestId,
                    BridgeErrorCategory.INVALID_PARAMETERS,
                    "refusing secret export: $key",
                )
            }
        }

        val preferences = collectExportablePreferences()
        val entry = ConfigBackup.exportEntry(ConfigBackup.PACKAGE, preferences)
        return BridgeCodec.ok(
            env.requestId,
            JSONObject().put("entries", JSONArray().put(entry)),
        )
    }

    private fun collectExportablePreferences(): Map<String, Map<String, Any?>> {
        // Preferences ONLY — never cookies / WebView storage / keystores.
        val out = linkedMapOf<String, Map<String, Any?>>()
        val safeNames = listOf(
            "fleet_bridge",
            "browser_night_mode",
            "content_blocker",
            "fleet_panels",
            "netid_spoof",
            "scanner_config",
            "evidence_store",
            "mesh_config", // ranges/base_domain/toggle only; mesh IPs never stored + stripped
        )
        for (name in safeNames) {
            val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
            val raw = prefs.all
            val stripped = ConfigBackup.stripSecrets(name, raw) ?: continue
            // Force-export external_control as false so restore never enables remote.
            val safe = stripped.toMutableMap()
            if (name == "fleet_bridge" && ConfigBackup.EXTERNAL_CONTROL_KEY in safe) {
                safe[ConfigBackup.EXTERNAL_CONTROL_KEY] = false
            }
            if (safe.isNotEmpty()) out[name] = safe
        }
        return out
    }

    private fun v1ConfigImport(env: EnvelopeV1): BridgeResponse {
        val policy = env.conflictPolicy ?: ConflictPolicy.SKIP
        val prefsArr = env.params.optJSONArray("preferences")
            ?: return BridgeCodec.err(
                env.requestId,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "preferences array required",
            )
        // Refuse secret prefs/keys in the payload.
        for (i in 0 until prefsArr.length()) {
            val p = prefsArr.optJSONObject(i) ?: continue
            val name = p.optString("name", "")
            ConfigBackup.refuseIfSecretRequested(listOf(name))?.let { reason ->
                return BridgeCodec.err(env.requestId, BridgeErrorCategory.INVALID_PARAMETERS, reason)
            }
            val entries = p.optJSONObject("entries")
            if (entries != null) {
                val keys = entries.keys().asSequence().toList()
                ConfigBackup.refuseIfSecretRequested(keys)?.let { reason ->
                    return BridgeCodec.err(env.requestId, BridgeErrorCategory.INVALID_PARAMETERS, reason)
                }
            }
        }

        if (env.dryRun) {
            return BridgeCodec.ok(
                env.requestId,
                JSONObject()
                    .put("dryRun", true)
                    .put("conflictPolicy", policy.wire)
                    .put("wouldApply", prefsArr.length())
                    .put("requiresConfirm", true),
            )
        }

        // Require on-device confirmation.
        if (!ConfigImportGate.consumeApproval(env.requestId)) {
            ConfigImportGate.submitPending(
                env.requestId,
                policy,
                ConfigImportGate.summarizePayload(env.params),
            )
            return BridgeCodec.err(
                env.requestId,
                BridgeErrorCategory.REQUIRES_CONFIRM,
                "on-device confirmation required for config.import",
            )
        }

        var applied = 0
        for (i in 0 until prefsArr.length()) {
            val p = prefsArr.optJSONObject(i) ?: continue
            val name = p.optString("name", "").trim()
            if (name.isEmpty() || name in ConfigBackup.SECRET_PREFS) continue
            val entriesObj = p.optJSONObject("entries") ?: continue
            val incoming = mutableMapOf<String, Any?>()
            val keys = entriesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k in ConfigBackup.SECRET_KEYS) continue
                incoming[k] = entriesObj.get(k)
            }
            val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
            val existing = prefs.all.toMap()
            val merged = ConfigBackup.resolveConflict(existing, incoming, policy)
            val editor = prefs.edit()
            // Clear keys not in merged only for overwrite; skip/merge keep others.
            if (policy == ConflictPolicy.OVERWRITE) {
                editor.clear()
            }
            for ((k, v) in merged) {
                when (v) {
                    null, JSONObject.NULL -> editor.remove(k)
                    is Boolean -> editor.putBoolean(k, v)
                    is Int -> editor.putInt(k, v)
                    is Long -> editor.putLong(k, v)
                    is Float -> editor.putFloat(k, v)
                    is String -> editor.putString(k, v)
                    is Set<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        editor.putStringSet(k, v as Set<String>)
                    }
                    else -> editor.putString(k, v.toString())
                }
            }
            // NEVER auto-enable external control via import.
            if (name == "fleet_bridge") {
                editor.putBoolean(ConfigBackup.EXTERNAL_CONTROL_KEY, false)
            }
            editor.apply()
            applied++
        }
        return BridgeCodec.ok(
            env.requestId,
            JSONObject()
                .put("applied", applied)
                .put("conflictPolicy", policy.wire)
                .put("externalControlForcedOff", true),
        )
    }

    private fun capabilities(req: BridgeRequest): BridgeResponse {
        val result = JSONObject()
            .put("protocol_major", BridgeProtocol.BRIDGE_PROTOCOL_MAJOR)
            .put("protocol_minor", BridgeProtocol.BRIDGE_PROTOCOL_MINOR)
            .put("package", context.packageName)
            .put("node_id", settings.nodeId)
            .put("operations", JSONArray(BridgeProtocol.ALL_OPERATIONS))
            .put("v1_operations", CapabilitiesRegistry.toJson())
            .put("browser_operations", BridgeProtocol.browserOperationsJson())
            .put("page_control_limits", BridgeProtocol.pageControlLimitsJson())
            .put("proxy_supported", true)
        return BridgeCodec.ok(req.id, result)
    }

    private fun openUrl(req: BridgeRequest): BridgeResponse {
        val url = req.params.optString("url", "").trim()
        if (url.isEmpty() || !isValidHttpUrl(url)) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "missing or invalid url",
            )
        }
        BridgeCommandBus.openUrl(url)
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_URL, url)
        }
        context.startActivity(launch)
        return BridgeCodec.ok(req.id, JSONObject().put("status", "opened"))
    }

    private fun panelList(req: BridgeRequest): BridgeResponse {
        val panels = PanelStore.get(context).panels.value
        val arr = JSONArray()
        panels.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("url", p.url)
                    .put("kind", p.kind.name),
            )
        }
        return BridgeCodec.ok(req.id, JSONObject().put("panels", arr))
    }

    private fun panelOpen(req: BridgeRequest): BridgeResponse {
        val panelId = req.params.optString("panel_id", "").trim()
        if (panelId.isEmpty()) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "missing panel_id",
            )
        }
        val panel = PanelStore.get(context).get(panelId)
            ?: return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.NOT_FOUND,
                "unknown panel_id: $panelId",
            )
        BridgeCommandBus.openUrl(panel.url)
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_URL, panel.url)
        }
        context.startActivity(launch)
        return BridgeCodec.ok(req.id, JSONObject().put("status", "opened"))
    }

    private fun reconSummary(req: BridgeRequest): BridgeResponse {
        val limit = req.params.optInt("limit", 50).coerceIn(1, 500)
        val since = if (req.params.has("since")) req.params.optLong("since") else null
        var entries = CaptureStore.exchanges.value
        if (since != null) {
            entries = entries.filter { it.requestStartedAt >= since }
        }
        val sliced = entries.takeLast(limit)
        val arr = JSONArray()
        sliced.forEach { ex ->
            arr.put(
                JSONObject()
                    .put("method", ex.method)
                    .put("url", ex.url)
                    .put("status", ex.statusCode ?: JSONObject.NULL)
                    .put("host", ex.host)
                    .put("ts", ex.requestStartedAt),
            )
        }
        return BridgeCodec.ok(
            req.id,
            JSONObject().put("count", sliced.size).put("entries", arr),
        )
    }

    private fun proxySet(req: BridgeRequest): BridgeResponse {
        if (!req.params.has("enabled") || req.params.get("enabled") !is Boolean) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "enabled:bool required",
            )
        }
        val enabled = req.params.getBoolean("enabled")
        return try {
            if (enabled) {
                val ok = LocalProxyService.start(context.applicationContext)
                if (!ok) {
                    return BridgeCodec.err(
                        req.id,
                        BridgeErrorCategory.PROXY_ERROR,
                        "proxy failed to start",
                    )
                }
            } else {
                LocalProxyService.stop()
            }
            BridgeCodec.ok(req.id, JSONObject().put("accepted", true).put("enabled", enabled))
        } catch (t: Throwable) {
            BridgeCodec.err(req.id, BridgeErrorCategory.PROXY_ERROR, t.message ?: "proxy error")
        }
    }

    private fun proxyStatus(req: BridgeRequest): BridgeResponse {
        val running = LocalProxyService.isRunning.value
        // The WebView accepts the running proxy's leaf certificates through
        // InspectionSslHandler (no static trust anchor), so interception works whenever the
        // proxy is running with a root. Kept for bridge compatibility.
        val caInstalled = running && LocalProxyService.activeRoot != null
        val result = JSONObject()
            .put("running", running)
            .put("port", LocalProxyService.port)
            .put("ca_installed", caInstalled)
        return BridgeCodec.ok(req.id, result)
    }

    private fun tabList(req: BridgeRequest): BridgeResponse {
        val limit = if (req.params.has("limit")) {
            val raw = req.params.get("limit")
            if (raw !is Number) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "limit must be integer")
            }
            val v = raw.toInt()
            if (v <= 0) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "limit must be >= 1")
            }
            v.coerceAtMost(PageDomScripts.MAX_TABS)
        } else {
            PageDomScripts.MAX_TABS
        }

        val ctrl = BrowserPageBridge.controller
        if (ctrl == null) {
            return BridgeCodec.ok(
                req.id,
                JSONObject()
                    .put("attached", false)
                    .put("count", 0)
                    .put("activeTabId", JSONObject.NULL)
                    .put("tabs", JSONArray()),
            )
        }
        val tabs = ctrl.listTabs(limit)
        val activeId = ctrl.activeTabId()
        val arr = JSONArray()
        tabs.forEach { t ->
            val obj = JSONObject()
                .put("tabId", t.tabId)
                .put("active", t.active)
                .put("isPrivate", t.isPrivate)
                .put("loading", t.loading)
                .put("canGoBack", t.canGoBack)
                .put("canGoForward", t.canGoForward)
            if (t.isPrivate) {
                obj.put("title", "")
                    .put("url", "")
                    .put("redacted", true)
            } else {
                obj.put("title", t.title.take(PageDomScripts.MAX_FIELD_CHARS))
                    .put("url", t.url.take(PageDomScripts.MAX_URL_CHARS))
                    .put("redacted", false)
            }
            arr.put(obj)
        }
        return BridgeCodec.ok(
            req.id,
            JSONObject()
                .put("attached", true)
                .put("count", tabs.size)
                .put("activeTabId", activeId ?: JSONObject.NULL)
                .put("tabs", arr),
        )
    }

    private fun pageRead(req: BridgeRequest): BridgeResponse {
        val maxChars = parseOptionalPositiveInt(req, "maxChars")?.let {
            PageDomScripts.clampReadChars(it)
        } ?: if (req.params.has("maxChars")) {
            return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "maxChars must be positive integer")
        } else {
            PageDomScripts.DEFAULT_READ_CHARS
        }

        val maxElements = parseOptionalPositiveInt(req, "maxElements")?.let {
            PageDomScripts.clampElements(it)
        } ?: if (req.params.has("maxElements")) {
            return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "maxElements must be positive integer")
        } else {
            PageDomScripts.DEFAULT_ELEMENTS
        }

        val (ctrl, tab, err) = resolveTargetTab(req, "read")
        if (err != null) return err

        return when (val out = ctrl!!.readPage(tab!!.tabId, maxChars, maxElements)) {
            is PageOpOutcome.Ok -> BridgeCodec.ok(
                req.id,
                PageDomScripts.sanitizeReadPayload(tab.tabId, out.value, maxChars, maxElements),
            )
            is PageOpOutcome.Err -> BridgeCodec.err(req.id, out.category, out.message)
        }
    }

    private fun pageNavigate(req: BridgeRequest): BridgeResponse {
        val urlRaw = req.params.opt("url")
        if (urlRaw !is String) {
            return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "missing or invalid url")
        }
        val url = urlRaw.trim()
        if (url.isEmpty() || url.length > PageDomScripts.MAX_URL_CHARS || !isValidHttpUrl(url)) {
            return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "missing or invalid url")
        }

        val (ctrl, tab, err) = resolveTargetTab(req, "control")
        if (err != null) return err

        return when (val out = ctrl!!.navigate(tab!!.tabId, url)) {
            is PageOpOutcome.Ok -> BridgeCodec.ok(req.id, out.value)
            is PageOpOutcome.Err -> BridgeCodec.err(req.id, out.category, out.message)
        }
    }

    private fun pageScroll(req: BridgeRequest): BridgeResponse {
        val hasDir = req.params.has("direction")
        val hasDelta = req.params.has("deltaY")
        if (!hasDir && !hasDelta) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "direction (up|down|top|bottom) or deltaY required",
            )
        }
        val direction = if (hasDir) {
            val raw = req.params.opt("direction") as? String
            if (raw == null) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "direction must be string")
            }
            ScrollDirection.parse(raw)
                ?: return BridgeCodec.err(
                    req.id,
                    BridgeErrorCategory.INVALID_PARAMETERS,
                    "direction must be up|down|top|bottom",
                )
        } else null

        val deltaY = if (hasDelta) {
            val raw = req.params.opt("deltaY")
            if (raw !is Number) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "deltaY must be integer")
            }
            val v = raw.toInt()
            if (v < -PageDomScripts.MAX_SCROLL_DELTA_Y || v > PageDomScripts.MAX_SCROLL_DELTA_Y) {
                return BridgeCodec.err(
                    req.id,
                    BridgeErrorCategory.INVALID_PARAMETERS,
                    "deltaY must be between -${PageDomScripts.MAX_SCROLL_DELTA_Y} and ${PageDomScripts.MAX_SCROLL_DELTA_Y}",
                )
            }
            v
        } else null

        val (ctrl, tab, err) = resolveTargetTab(req, "control")
        if (err != null) return err

        return when (val out = ctrl!!.scroll(tab!!.tabId, direction, deltaY)) {
            is PageOpOutcome.Ok -> BridgeCodec.ok(
                req.id,
                JSONObject()
                    .put("tabId", out.value.tabId)
                    .put("scrolled", out.value.scrolled)
                    .put("scrollY", out.value.scrollY),
            )
            is PageOpOutcome.Err -> BridgeCodec.err(req.id, out.category, out.message)
        }
    }

    private fun pageBack(req: BridgeRequest): BridgeResponse {
        val (ctrl, tab, err) = resolveTargetTab(req, "control")
        if (err != null) return err

        return when (val out = ctrl!!.goBack(tab!!.tabId)) {
            is PageOpOutcome.Ok -> BridgeCodec.ok(
                req.id,
                JSONObject()
                    .put("tabId", out.value.tabId)
                    .put("navigatedBack", out.value.navigatedBack)
                    .put("canGoBack", out.value.canGoBack),
            )
            is PageOpOutcome.Err -> BridgeCodec.err(req.id, out.category, out.message)
        }
    }

    private fun pageClick(req: BridgeRequest): BridgeResponse {
        val ref = parseRequiredRef(req) ?: return BridgeCodec.err(
            req.id,
            BridgeErrorCategory.INVALID_PARAMETERS,
            "valid ref (el-<n>) required",
        )
        val (ctrl, tab, err) = resolveTargetTab(req, "control")
        if (err != null) return err

        val fingerprint = PageActionGate.computeFingerprint(
            op = BridgeProtocol.OP_PAGE_CLICK,
            tabId = tab!!.tabId,
            ref = ref,
        )
        val summary = "Click element $ref on ${tab.url.ifBlank { tab.tabId }}"
        enforcePageConfirmation(req, BridgeProtocol.OP_PAGE_CLICK, tab, summary, fingerprint)?.let { return it }

        return when (val out = ctrl!!.click(tab.tabId, ref)) {
            is PageOpOutcome.Ok -> BridgeCodec.ok(
                req.id,
                JSONObject()
                    .put("tabId", out.value.tabId)
                    .put("ref", out.value.ref)
                    .put("clicked", true)
                    .put("tag", out.value.tag)
                    .put("label", out.value.label),
            )
            is PageOpOutcome.Err -> BridgeCodec.err(req.id, out.category, out.message)
        }
    }

    private fun pageType(req: BridgeRequest): BridgeResponse {
        val ref = parseRequiredRef(req) ?: return BridgeCodec.err(
            req.id,
            BridgeErrorCategory.INVALID_PARAMETERS,
            "valid ref (el-<n>) required",
        )
        val textRaw = req.params.opt("text")
        if (textRaw !is String) {
            return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "text:string required")
        }
        if (textRaw.length > PageDomScripts.MAX_TYPE_CHARS) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "text exceeds max ${PageDomScripts.MAX_TYPE_CHARS} chars",
            )
        }
        val clear = if (req.params.has("clear")) {
            val raw = req.params.opt("clear")
            if (raw !is Boolean) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "clear must be bool")
            }
            raw
        } else {
            true
        }

        val (ctrl, tab, err) = resolveTargetTab(req, "control")
        if (err != null) return err

        val fingerprint = PageActionGate.computeFingerprint(
            op = BridgeProtocol.OP_PAGE_TYPE,
            tabId = tab!!.tabId,
            ref = ref,
            text = textRaw,
            clear = clear,
        )
        val preview = textRaw.replace(Regex("\\s+"), " ").take(80)
        val summary = "Type ${textRaw.length} chars into $ref on ${tab.url.ifBlank { tab.tabId }} ('$preview')"
        enforcePageConfirmation(req, BridgeProtocol.OP_PAGE_TYPE, tab, summary, fingerprint)?.let { return it }

        return when (val out = ctrl!!.type(tab.tabId, ref, textRaw, clear)) {
            is PageOpOutcome.Ok -> BridgeCodec.ok(
                req.id,
                JSONObject()
                    .put("tabId", out.value.tabId)
                    .put("ref", out.value.ref)
                    .put("typed", true)
                    .put("length", out.value.length),
            )
            is PageOpOutcome.Err -> BridgeCodec.err(req.id, out.category, out.message)
        }
    }

    private fun pageSubmit(req: BridgeRequest): BridgeResponse {
        val ref = parseRequiredRef(req) ?: return BridgeCodec.err(
            req.id,
            BridgeErrorCategory.INVALID_PARAMETERS,
            "valid ref (el-<n>) required",
        )
        val (ctrl, tab, err) = resolveTargetTab(req, "control")
        if (err != null) return err

        val fingerprint = PageActionGate.computeFingerprint(
            op = BridgeProtocol.OP_PAGE_SUBMIT,
            tabId = tab!!.tabId,
            ref = ref,
        )
        val summary = "Submit form via $ref on ${tab.url.ifBlank { tab.tabId }}"
        enforcePageConfirmation(req, BridgeProtocol.OP_PAGE_SUBMIT, tab, summary, fingerprint)?.let { return it }

        return when (val out = ctrl!!.submit(tab.tabId, ref)) {
            is PageOpOutcome.Ok -> BridgeCodec.ok(
                req.id,
                JSONObject()
                    .put("tabId", out.value.tabId)
                    .put("ref", out.value.ref)
                    .put("submitted", true),
            )
            is PageOpOutcome.Err -> BridgeCodec.err(req.id, out.category, out.message)
        }
    }

    private fun enforcePageConfirmation(
        req: BridgeRequest,
        op: String,
        tab: BridgeTabInfo,
        summary: String,
        fingerprint: String,
    ): BridgeResponse? {
        val hasConfirm = req.params.has("confirmId")
        val confirmId = if (hasConfirm) {
            val raw = req.params.opt("confirmId")
            if (raw !is String || raw.trim().isEmpty()) {
                return BridgeCodec.err(
                    req.id,
                    BridgeErrorCategory.INVALID_PARAMETERS,
                    "confirmId must be non-empty string",
                )
            }
            raw.trim()
        } else {
            ""
        }

        if (confirmId.isEmpty()) {
            val pending = PageActionGate.requestConfirmation(
                op = op,
                tabId = tab.tabId,
                url = tab.url,
                summary = summary,
                fingerprint = fingerprint,
            )
            val meta = JSONObject()
                .put("confirmId", pending.confirmId)
                .put("op", pending.op)
                .put("tabId", pending.tabId)
                .put("url", pending.url)
                .put("summary", pending.summary)
                .put("expiresAtMs", pending.expiresAtMs)
            return BridgeResponse(
                id = req.id,
                ok = false,
                result = meta,
                error = BridgeError(
                    BridgeErrorCategory.REQUIRES_CONFIRM,
                    "owner confirmation required for $op",
                ),
            )
        }

        val outcome = PageActionGate.consumeApproval(confirmId, fingerprint)
        if (outcome != PageActionGate.ConsumeResult.APPROVED) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.REQUIRES_CONFIRM,
                "$op not confirmed: ${outcome.reason}",
            )
        }
        return null
    }

    private fun resolveTargetTab(
        req: BridgeRequest,
        verb: String,
    ): Triple<BrowserPageController?, BridgeTabInfo?, BridgeResponse?> {
        val requestedTabId = if (req.params.has("tabId")) {
            val raw = req.params.opt("tabId")
            if (raw !is String || raw.trim().isEmpty()) {
                return Triple(
                    null,
                    null,
                    BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "tabId must be non-empty string"),
                )
            }
            raw.trim()
        } else {
            null
        }

        val ctrl = BrowserPageBridge.controller
            ?: return Triple(
                null,
                null,
                BridgeCodec.err(req.id, BridgeErrorCategory.NOT_FOUND, "no active browser page attached"),
            )

        val targetId = requestedTabId ?: ctrl.activeTabId()
            ?: return Triple(
                null,
                null,
                BridgeCodec.err(req.id, BridgeErrorCategory.NOT_FOUND, "no active tab"),
            )

        val tab = ctrl.getTab(targetId)
            ?: return Triple(
                null,
                null,
                BridgeCodec.err(req.id, BridgeErrorCategory.NOT_FOUND, "unknown tabId: $targetId"),
            )

        if (tab.isPrivate) {
            return Triple(
                null,
                null,
                BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "cannot $verb private tab"),
            )
        }
        return Triple(ctrl, tab, null)
    }

    private fun parseRequiredRef(req: BridgeRequest): String? {
        val raw = req.params.opt("ref") as? String ?: return null
        val ref = raw.trim()
        return if (PageDomScripts.isValidRef(ref)) ref else null
    }

    private fun parseOptionalPositiveInt(req: BridgeRequest, key: String): Int? {
        if (!req.params.has(key)) return null
        val raw = req.params.opt(key)
        if (raw !is Number) return null
        val v = raw.toInt()
        return if (v > 0) v else null
    }

    private fun isValidHttpUrl(url: String): Boolean {
        return try {
            val u = Uri.parse(url)
            val scheme = u.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !u.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    // ---- Ad/tracker blocker + tab sandbox ops -------------------------------------------------

    private fun unknownParams(req: BridgeRequest, allowed: Set<String>): BridgeResponse? {
        val extra = req.params.keys().asSequence().filter { it !in allowed }.sorted().toList()
        if (extra.isEmpty()) return null
        return BridgeCodec.err(
            req.id,
            BridgeErrorCategory.INVALID_PARAMETERS,
            "unknown parameter(s) for ${req.op}: ${extra.joinToString(",") { it.take(40) }}",
        )
    }

    private fun blockerStatusJson(): JSONObject {
        val privacy = PrivacySettings.get(context)
        val pages = PrivacyStats.pages.value.values
        val bundledByCategory = JSONObject()
        TrackerCategory.values().forEach { c ->
            bundledByCategory.put(c.name.lowercase(), TrackerList.HOSTS[c].orEmpty().size)
        }
        val updateCount = context.applicationContext
            .getSharedPreferences("tracker_list_update", Context.MODE_PRIVATE)
            .getInt("count", 0)
        return JSONObject()
            .put("enabled", privacy.blockTrackers.value)
            .put(
                "stats",
                JSONObject()
                    .put("sessionBlocked", PrivacyStats.sessionBlocked.value)
                    .put("pagesTracked", pages.size)
                    .put("blockedOnTrackedPages", pages.sumOf { it.blockedCount })
                    .put("observedOnTrackedPages", pages.sumOf { it.observedCount }),
            )
            .put(
                "rules",
                JSONObject()
                    .put("source", "bundled_host_suffix_list")
                    .put("bundledHosts", TrackerList.HOSTS.values.sumOf { it.size })
                    .put("bundledByCategory", bundledByCategory)
                    .put("updateHosts", updateCount)
                    .put("thirdPartyOnly", true),
            )
            .put("allowlistCount", privacy.allowlist.value.size)
    }

    private fun blockerStatus(req: BridgeRequest): BridgeResponse =
        BridgeCodec.ok(req.id, blockerStatusJson())

    private fun blockerSet(req: BridgeRequest): BridgeResponse {
        unknownParams(req, setOf("enabled"))?.let { return it }
        if (!req.params.has("enabled") || req.params.get("enabled") !is Boolean) {
            return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "enabled:bool required")
        }
        val enabled = req.params.getBoolean("enabled")
        PrivacySettings.get(context).setBlockTrackers(enabled)
        return BridgeCodec.ok(req.id, blockerStatusJson().put("accepted", true))
    }

    private fun sandboxEntry(name: String): JSONObject = JSONObject()
        .put("id", name)
        .put("name", name)
        .put("isolated", true)
        .put("storagePolicy", "isolated_profile")
        .put("isDefault", false)

    private fun sandboxList(req: BridgeRequest): BridgeResponse {
        val access = SandboxBridgeRuntime.access
        val supported = access.isSupported()
        val names = if (supported) SandboxBridgeAccess.visibleNames(access.list()) else emptyList()
        val shown = names.take(BridgeProtocol.MAX_SANDBOXES_LISTED)
        val arr = JSONArray()
        shown.forEach { arr.put(sandboxEntry(it)) }
        return BridgeCodec.ok(
            req.id,
            JSONObject()
                .put("supported", supported)
                .put("count", shown.size)
                .put("total", names.size)
                .put("truncated", names.size > shown.size)
                .put("defaultProfile", "Default")
                .put("sandboxes", arr),
        )
    }

    /** Returns the validated sandbox id, or an error response. */
    private fun resolveSandbox(req: BridgeRequest): Pair<String?, BridgeResponse?> {
        val raw = req.params.opt("sandboxId")
        if (raw !is String) {
            return null to BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "sandboxId:string required")
        }
        val id = raw.trim()
        if (id.isEmpty() || !SandboxBridgeAccess.isExposedId(id)) {
            return null to BridgeCodec.err(
                req.id,
                BridgeErrorCategory.INVALID_PARAMETERS,
                "sandboxId must be 1-${BridgeProtocol.MAX_SANDBOX_ID_CHARS} letters, digits, '-' or '_'",
            )
        }
        val access = SandboxBridgeRuntime.access
        if (!access.isSupported()) {
            return null to BridgeCodec.err(req.id, BridgeErrorCategory.NOT_FOUND, "sandboxes not supported on this WebView")
        }
        if (id !in SandboxBridgeAccess.visibleNames(access.list())) {
            return null to BridgeCodec.err(req.id, BridgeErrorCategory.NOT_FOUND, "unknown sandboxId: $id")
        }
        return id to null
    }

    private fun sandboxOpen(req: BridgeRequest): BridgeResponse {
        unknownParams(req, setOf("sandboxId", "url"))?.let { return it }
        val url = if (req.params.has("url")) {
            val raw = req.params.opt("url")
            if (raw !is String) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "missing or invalid url")
            }
            val u = raw.trim()
            if (u.isEmpty() || u.length > PageDomScripts.MAX_URL_CHARS || !isValidHttpUrl(u)) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "missing or invalid url")
            }
            u
        } else {
            DEFAULT_SANDBOX_URL
        }
        val (id, err) = resolveSandbox(req)
        if (err != null) return err
        BridgeCommandBus.openSandbox(url, id!!)
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_URL, url)
            putExtra(EXTRA_OPEN_SANDBOX, id)
        }
        context.startActivity(launch)
        return BridgeCodec.ok(
            req.id,
            JSONObject().put("status", "opened").put("sandboxId", id).put("url", url),
        )
    }

    private fun sandboxDelete(req: BridgeRequest): BridgeResponse {
        unknownParams(req, setOf("sandboxId", "confirmId"))?.let { return it }
        val (id, err) = resolveSandbox(req)
        if (err != null) return err
        val sandboxId = id!!

        val confirmId = if (req.params.has("confirmId")) {
            val raw = req.params.opt("confirmId")
            if (raw !is String || raw.trim().isEmpty()) {
                return BridgeCodec.err(req.id, BridgeErrorCategory.INVALID_PARAMETERS, "confirmId must be non-empty string")
            }
            raw.trim()
        } else {
            ""
        }
        val fingerprint = PageActionGate.computeFingerprint(
            op = BridgeProtocol.OP_SANDBOX_DELETE,
            tabId = "sandbox:$sandboxId",
            ref = "delete",
        )
        if (confirmId.isEmpty()) {
            val pending = PageActionGate.requestConfirmation(
                op = BridgeProtocol.OP_SANDBOX_DELETE,
                tabId = "sandbox:$sandboxId",
                url = "",
                summary = "Delete sandbox \"$sandboxId\" and all of its cookies and storage",
                fingerprint = fingerprint,
            )
            return BridgeResponse(
                id = req.id,
                ok = false,
                result = JSONObject()
                    .put("confirmId", pending.confirmId)
                    .put("op", pending.op)
                    .put("sandboxId", sandboxId)
                    .put("summary", pending.summary)
                    .put("expiresAtMs", pending.expiresAtMs),
                error = BridgeError(
                    BridgeErrorCategory.REQUIRES_CONFIRM,
                    "owner confirmation required for ${BridgeProtocol.OP_SANDBOX_DELETE}",
                ),
            )
        }
        val outcome = PageActionGate.consumeApproval(confirmId, fingerprint)
        if (outcome != PageActionGate.ConsumeResult.APPROVED) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.REQUIRES_CONFIRM,
                "${BridgeProtocol.OP_SANDBOX_DELETE} not confirmed: ${outcome.reason}",
            )
        }
        if (!SandboxBridgeRuntime.access.delete(sandboxId)) {
            return BridgeCodec.err(
                req.id,
                BridgeErrorCategory.INTERNAL,
                "sandbox could not be deleted; close any browser tab using it first",
            )
        }
        return BridgeCodec.ok(req.id, JSONObject().put("deleted", true).put("sandboxId", sandboxId))
    }

    companion object {
        private const val TAG = "BridgeDispatcher"
        const val EXTRA_OPEN_URL = "com.victorious.browser.extra.OPEN_URL"
        const val EXTRA_OPEN_SANDBOX = "com.victorious.browser.extra.OPEN_SANDBOX"
        /** Same start page the Sandboxes screen uses when opening a sandbox. */
        const val DEFAULT_SANDBOX_URL = "https://example.com"
    }
}
