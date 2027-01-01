package com.victorious.browser.backup

import com.victorious.browser.browser.Bookmark
import com.victorious.browser.browser.HistoryEntry
import com.victorious.browser.browser.ReadingListItem
import com.victorious.browser.webext.ExtensionCodec
import com.victorious.browser.webext.ExtensionRegistry
import com.victorious.browser.browser.PermissionDecision
import com.victorious.browser.browser.SavedCredential
import com.victorious.browser.browser.SitePermission
import com.victorious.browser.panels.Panel
import com.victorious.browser.panels.PanelKind
import com.victorious.browser.userscript.UserScript
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/** Pure JVM tests for backup encryption, payload format, merge rules, and exclusions. */
class BackupRestoreTest {

    private val pass = "correct horse battery".toCharArray()

    private fun sample(): BackupPayload = BackupPayload(
        createdAt = 1_700_000_000_000L,
        bookmarks = listOf(
            BackupBookmark("https://example.com/", "Example"),
            BackupBookmark("https://kotlinlang.org/", "Kotlin", folder = "Dev", favorite = true),
        ),
        settings = linkedMapOf(
            BackupSettingKeys.SEARCH_ENGINE to "BRAVE",
            BackupSettingKeys.TEXT_ZOOM to 125,
            BackupSettingKeys.AD_BLOCKING to true,
            BackupSettingKeys.ADBLOCK_ALLOWLIST to listOf("news.example"),
            BackupSettingKeys.DOH_PROVIDER to "CLOUDFLARE",
        ),
        adblockLists = BackupAdblockLists(
            presetEnabled = mapOf("easylist" to true, "easyprivacy" to false),
            custom = listOf(Triple("My list", "https://lists.example/custom.txt", true)),
        ),
        adblockMyRules = "||mine.example^\nexample.com##.banner",
        fleetPanels = listOf(Panel("p1", "Headscale", "http://100.64.0.1:8080/", PanelKind.HEADSCALE_ADMIN, true)),
        sitePermissions = mapOf("example.com" to mapOf(SitePermission.CAMERA to PermissionDecision.ALLOW)),
        fireproof = listOf("bank.example"),
        userScripts = listOf(UserScript("u1", "Hello", "example.com", "console.log(1)", true)),
        userscriptExtensionsJson = ExtensionCodec.encode(emptyList(), emptyMap()),
        history = listOf(HistoryEntry("https://history.example/page", "History page", 1_700_000_000_000L, 3)),
        readingList = listOf(
            ReadingListItem("r1", "https://read.example/one", "Read one", 10L, read = false),
            ReadingListItem("r2", "https://read.example/two", "Read two", 11L, read = true),
        ),
        passwords = listOf(SavedCredential("c1", "https://example.com", "example.com", "alice", "s3cret-pw", 1L, 2L)),
        neverSaveOrigins = listOf("https://never.example"),
    )

    private fun expectError(expected: BackupError, block: () -> Unit) {
        try {
            block()
            fail("expected " + expected)
        } catch (e: BackupException) {
            assertEquals(expected, e.error)
        }
    }

    @Test
    fun round_trip_encrypt_decrypt_preserves_every_section() {
        val plain = BackupPayloadCodec.encode(sample())
        val file = BackupCrypto.encrypt(plain, pass)
        val back = BackupPayloadCodec.decode(BackupCrypto.decrypt(file, pass))
        assertEquals(sample().bookmarks, back.bookmarks)
        assertEquals("BRAVE", back.settings?.get(BackupSettingKeys.SEARCH_ENGINE))
        assertEquals(125, back.settings?.get(BackupSettingKeys.TEXT_ZOOM))
        assertEquals(true, back.settings?.get(BackupSettingKeys.AD_BLOCKING))
        assertEquals(listOf("news.example"), back.settings?.get(BackupSettingKeys.ADBLOCK_ALLOWLIST))
        assertEquals(sample().adblockLists, back.adblockLists)
        assertEquals(sample().fleetPanels, back.fleetPanels)
        assertEquals(sample().sitePermissions, back.sitePermissions)
        assertEquals(sample().fireproof, back.fireproof)
        assertEquals(sample().userScripts, back.userScripts)
        assertEquals(sample().history, back.history)
        assertEquals(sample().readingList, back.readingList)
        assertNotNull(back.userscriptExtensionsJson)
        assertEquals(
            ExtensionCodec.decode(sample().userscriptExtensionsJson).extensions,
            ExtensionCodec.decode(back.userscriptExtensionsJson).extensions,
        )
        assertEquals(sample().passwords, back.passwords)
        assertEquals(sample().neverSaveOrigins, back.neverSaveOrigins)
        assertEquals(BackupSection.entries.toSet(), back.presentSections())
    }

    @Test
    fun favorites_restore_with_saved_pages_and_merge_preserves_existing_choice() {
        val incoming = listOf(BackupBookmark("https://example.com/", "Example", favorite = true))
        val existing = listOf(Bookmark("https://example.com/", "Mine", favorite = false))
        assertEquals(existing, BackupMerge.bookmarks(existing, incoming, RestoreMode.MERGE).result)
        val replaced = BackupMerge.bookmarks(existing, incoming, RestoreMode.REPLACE)
        assertEquals(listOf(Bookmark("https://example.com/", "Example", favorite = true)), replaced.result)
    }

    @Test
    fun file_header_is_versioned_and_contents_are_not_readable() {
        val file = BackupCrypto.encrypt(BackupPayloadCodec.encode(sample()), pass)
        val header = JSONObject(String(file, Charsets.UTF_8))
        assertEquals(BackupCrypto.FORMAT, header.getString("format"))
        assertEquals(1, header.getInt("version"))
        assertEquals("AES-256-GCM", header.getString("cipher"))
        assertEquals("PBKDF2-HMAC-SHA256", header.getString("kdf"))
        assertTrue(header.getInt("iterations") >= 310_000)
        assertEquals(16, Base64.getDecoder().decode(header.getString("salt")).size)
        assertEquals(12, Base64.getDecoder().decode(header.getString("nonce")).size)
        val text = String(file, Charsets.UTF_8)
        for (secret in listOf("s3cret-pw", "alice", "example.com", "Headscale", "console.log")) {
            assertFalse("plaintext leaked: " + secret, text.contains(secret))
        }
    }

    @Test
    fun each_export_uses_fresh_salt_and_nonce() {
        val plain = BackupPayloadCodec.encode(sample())
        val a = JSONObject(String(BackupCrypto.encrypt(plain, pass)))
        val b = JSONObject(String(BackupCrypto.encrypt(plain, pass)))
        assertFalse(a.getString("salt") == b.getString("salt"))
        assertFalse(a.getString("nonce") == b.getString("nonce"))
        assertFalse(a.getString("data") == b.getString("data"))
    }

    @Test
    fun wrong_passphrase_is_rejected() {
        val file = BackupCrypto.encrypt(BackupPayloadCodec.encode(sample()), pass)
        expectError(BackupError.WRONG_PASSPHRASE) { BackupCrypto.decrypt(file, "wrong passphrase".toCharArray()) }
    }

    @Test
    fun tampered_ciphertext_is_detected() {
        val file = BackupCrypto.encrypt(BackupPayloadCodec.encode(sample()), pass)
        val o = JSONObject(String(file))
        val data = Base64.getDecoder().decode(o.getString("data"))
        data[data.size / 2] = (data[data.size / 2].toInt() xor 0x01).toByte()
        o.put("data", Base64.getEncoder().encodeToString(data))
        expectError(BackupError.WRONG_PASSPHRASE) { BackupCrypto.decrypt(o.toString().toByteArray(), pass) }
    }

    @Test
    fun tampered_header_is_detected() {
        val file = BackupCrypto.encrypt(BackupPayloadCodec.encode(sample()), pass)
        val o = JSONObject(String(file))
        o.put("iterations", 400_000) // still above the minimum, but not what was signed
        expectError(BackupError.WRONG_PASSPHRASE) { BackupCrypto.decrypt(o.toString().toByteArray(), pass) }
    }

    @Test
    fun weakened_kdf_is_rejected() {
        val file = BackupCrypto.encrypt(BackupPayloadCodec.encode(sample()), pass)
        val o = JSONObject(String(file))
        o.put("iterations", 1000)
        expectError(BackupError.WEAK_KDF) { BackupCrypto.decrypt(o.toString().toByteArray(), pass) }
    }

    @Test
    fun newer_format_version_is_reported() {
        val file = BackupCrypto.encrypt(BackupPayloadCodec.encode(sample()), pass)
        val o = JSONObject(String(file))
        o.put("version", 2)
        expectError(BackupError.NEWER_FORMAT) { BackupCrypto.decrypt(o.toString().toByteArray(), pass) }

        val newerPayload = JSONObject(String(BackupPayloadCodec.encode(sample()))).put("version", 7)
        expectError(BackupError.NEWER_FORMAT) { BackupPayloadCodec.decode(newerPayload.toString().toByteArray()) }
    }

    @Test
    fun non_backup_and_corrupt_files_are_reported() {
        expectError(BackupError.NOT_A_BACKUP) { BackupCrypto.parseEnvelope("hello world".toByteArray()) }
        expectError(BackupError.NOT_A_BACKUP) { BackupCrypto.parseEnvelope("{\"format\":\"other\"}".toByteArray()) }
        val file = BackupCrypto.encrypt(BackupPayloadCodec.encode(sample()), pass)
        val o = JSONObject(String(file))
        o.remove("data")
        expectError(BackupError.CORRUPT) { BackupCrypto.parseEnvelope(o.toString().toByteArray()) }
        expectError(BackupError.CORRUPT) { BackupPayloadCodec.decode("not json".toByteArray()) }
    }

    @Test
    fun passphrase_rules_require_length_and_confirmation() {
        assertNotNull(BackupCrypto.passphraseProblem("short", "short"))
        assertNotNull(BackupCrypto.passphraseProblem("long enough pass", "different pass"))
        assertNull(BackupCrypto.passphraseProblem("long enough pass", "long enough pass"))
    }

    @Test
    fun unknown_sections_are_kept_aside_and_skipped() {
        val root = JSONObject(String(BackupPayloadCodec.encode(sample())))
        root.getJSONObject("sections").put("futureSection", JSONObject().put("items", org.json.JSONArray()))
        val decoded = BackupPayloadCodec.decode(root.toString().toByteArray())
        assertEquals(listOf("futureSection"), decoded.unknownSections)
        assertEquals(2, decoded.bookmarks?.size)
    }

    @Test
    fun only_selected_sections_are_exported_and_passwords_default_off() {
        assertFalse(BackupSection.PASSWORDS.defaultSelected)
        assertFalse(BackupSection.HISTORY.defaultSelected)
        val chosen = BackupSection.entries.filter { it.defaultSelected }.toSet()
        val exported = sample().only(chosen)
        assertNull(exported.passwords)
        assertNull(exported.neverSaveOrigins)
        assertNull(exported.history)
        assertNotNull(exported.bookmarks)
        val decoded = BackupPayloadCodec.decode(BackupPayloadCodec.encode(exported))
        assertFalse(BackupSection.PASSWORDS in decoded.presentSections())
        assertFalse(BackupSection.HISTORY in decoded.presentSections())
        assertFalse(String(BackupPayloadCodec.encode(exported)).contains("s3cret-pw"))
    }

    @Test
    fun forbidden_data_is_never_part_of_the_payload_or_settings_allowlist() {
        val json = String(BackupPayloadCodec.encode(sample()))
        val sections = JSONObject(json).getJSONObject("sections")
        val names = sections.keys().asSequence().toSet()
        assertEquals(BackupSection.entries.map { it.key }.toSet(), names)
        val sectionsJson = JSONObject(json).getJSONObject("sections")
        // Browsing history is an optional section; proxy HTTP history / captures are not.
        for (bad in listOf("cookies", "cookieJar", "proxyHistory", "httpHistory", "privateKey", "private_key", "caKey", "pairing", "trust", "proxyCa", "captures")) {
            assertFalse(bad, json.contains(bad, ignoreCase = true))
        }
        // The only "cookie" mention allowed is the cookie-popup privacy toggle.
        val withoutToggle = json.replace(BackupSettingKeys.P_COOKIE_POPUPS, "")
        assertFalse(withoutToggle.contains("cookie", ignoreCase = true))
        assertEquals(sectionsJson.length(), sections.length())
        for (key in BackupSettingKeys.ALLOWED) {
            for (bad in listOf("cookiejar", "history", "apikey", "token", "secret", "pair", "cert")) {
                assertFalse(key, key.contains(bad, ignoreCase = true))
            }
        }
        // Unknown setting keys smuggled into a file are dropped on import.
        val root = JSONObject(json)
        root.getJSONObject("sections").getJSONObject("settings").put("proxyCaPrivateKey", "AAAA")
        val decoded = BackupPayloadCodec.decode(root.toString().toByteArray())
        assertFalse(decoded.settings!!.containsKey("proxyCaPrivateKey"))
    }

    @Test
    fun reading_list_backup_holds_entries_only_not_offline_files() {
        val withCopy = sample().copy(
            readingList = listOf(
                ReadingListItem(
                    "r1", "https://read.example/one", "Read one", 10L, read = true,
                    offlineArchive = "abc123.mht", offlineText = "abc123.txt", offlineBytes = 4096, faviconFile = "fav_abc123.png",
                ),
                ReadingListItem("r2", "file:///sdcard/x.html", "Not a web page", 12L),
            ),
        )
        val json = String(BackupPayloadCodec.encode(withCopy))
        assertFalse(json.contains(".mht"))
        assertFalse(json.contains("abc123"))
        assertFalse(json.contains("fav_"))
        val back = BackupPayloadCodec.decode(json.toByteArray()).readingList!!
        assertEquals(1, back.size)
        assertEquals("https://read.example/one", back[0].url)
        assertTrue(back[0].read)
        assertNull(back[0].offlineArchive)
        assertNull(back[0].offlineText)
        assertEquals(0L, back[0].offlineBytes)
        assertEquals(2, withCopy.count(BackupSection.READING_LIST))
        assertTrue(BackupSection.READING_LIST.defaultSelected)
        assertNull(withCopy.only(setOf(BackupSection.BOOKMARKS)).readingList)
    }

    @Test
    fun reading_list_merge_keeps_mine_and_replace_uses_backup() {
        val mine = listOf(
            ReadingListItem("m1", "https://a.example/", "Mine A", 1L, read = true, offlineArchive = "aaa.mht", offlineBytes = 10),
            ReadingListItem("m2", "https://only-mine.example/", "Only mine", 2L),
        )
        val backup = listOf(
            ReadingListItem("b1", "https://A.example/#top", "Backup A", 3L),
            ReadingListItem("b2", "https://new.example/", "New", 4L),
        )
        val merged = BackupMerge.readingList(mine, backup, RestoreMode.MERGE)
        assertEquals(listOf("https://a.example/", "https://only-mine.example/", "https://new.example/"), merged.result.map { it.url })
        assertEquals("Mine A", merged.result[0].title)
        assertTrue(merged.result[0].read)
        assertEquals("aaa.mht", merged.result[0].offlineArchive)
        assertEquals(1, merged.added)
        assertEquals(1, merged.skippedDuplicates)

        val replaced = BackupMerge.readingList(mine, backup, RestoreMode.REPLACE)
        assertEquals(listOf("https://A.example/#top", "https://new.example/"), replaced.result.map { it.url })
        // A page still listed keeps the offline copy already on this phone.
        assertEquals("aaa.mht", replaced.result[0].offlineArchive)
        assertEquals("m1", replaced.result[0].id)
    }

    @Test
    fun settings_merge_keeps_current_settings_in_repository_source() {
        val candidates = listOf(
            "src/main/java/com/victorious/browser/backup/BackupRepository.kt",
            "app/src/main/java/com/victorious/browser/backup/BackupRepository.kt",
        ).map { java.io.File(it) }
        val src = candidates.firstOrNull { it.exists() }?.readText()!!
        assertTrue(src.contains("if (replace) applySettings(p.settings.orEmpty())"))
        val mgr = listOf(
            "src/main/java/com/victorious/browser/browser/privacy/AdblockListManager.kt",
            "app/src/main/java/com/victorious/browser/browser/privacy/AdblockListManager.kt",
        ).map { java.io.File(it) }.firstOrNull { it.exists() }?.readText()!!
        assertTrue(mgr.contains("if (replace) presetEnabled[p.id]"))
    }

    @Test
    fun repository_source_never_touches_forbidden_stores() {
        val candidates = listOf(
            "src/main/java/com/victorious/browser/backup/BackupRepository.kt",
            "app/src/main/java/com/victorious/browser/backup/BackupRepository.kt",
        ).map { java.io.File(it) }
        val src = candidates.firstOrNull { it.exists() }?.readText()
        assertNotNull("BackupRepository.kt not found from " + java.io.File(".").absolutePath, src)
        for (bad in listOf("CookieManager", "CaptureStore", "ProxyHistory", "HttpHistory", "LocalCaProvider", "MeshBridge", "ControllerAllowlist", "TabSession")) {
            assertFalse(bad, src!!.contains(bad))
        }
    }

    @Test
    fun bookmark_merge_dedupes_and_replace_discards_existing() {
        val existing = listOf(Bookmark("https://example.com", "Old title"), Bookmark("https://keep.example/", "Keep"))
        val incoming = listOf(
            BackupBookmark("https://EXAMPLE.com", "New title"),
            BackupBookmark("https://new.example/", "New"),
            BackupBookmark("https://new.example/", "New again"),
            BackupBookmark("javascript:alert(1)", "bad"),
        )
        val merged = BackupMerge.bookmarks(existing, incoming, RestoreMode.MERGE)
        assertEquals(listOf("https://example.com", "https://keep.example/", "https://new.example/"), merged.result.map { it.url })
        assertEquals("Old title", merged.result[0].title)
        assertEquals(1, merged.added)
        assertEquals(2, merged.skippedDuplicates)

        val replaced = BackupMerge.bookmarks(existing, incoming, RestoreMode.REPLACE)
        assertEquals(listOf("https://EXAMPLE.com", "https://new.example/"), replaced.result.map { it.url })
    }

    @Test
    fun panel_script_and_password_merge_dedupe() {
        val panels = BackupMerge.panels(
            listOf(Panel("a", "Mine", "http://127.0.0.1:3000/", PanelKind.LOCAL_HTTP)),
            listOf(
                Panel("b", "Same url", "http://127.0.0.1:3000", PanelKind.OTHER),
                Panel("a", "Other panel", "http://localhost:8080/", PanelKind.OTHER),
            ),
            RestoreMode.MERGE,
        )
        assertEquals(2, panels.result.size)
        assertEquals(1, panels.skippedDuplicates)
        assertEquals(2, panels.result.map { it.id }.toSet().size)

        val scripts = BackupMerge.userScripts(
            listOf(UserScript("s1", "A", "example.com", "x()")),
            listOf(UserScript("s2", "A copy", "Example.com", "x()"), UserScript("s1", "B", "b.example", "y()")),
            RestoreMode.MERGE,
        )
        assertEquals(2, scripts.result.size)
        assertEquals(2, scripts.result.map { it.id }.toSet().size)

        val mine = SavedCredential("c1", "https://example.com", "example.com", "alice", "mine", 1, 1)
        val pw = BackupMerge.passwords(
            listOf(mine),
            listOf(
                SavedCredential("c9", "https://example.com", "example.com", "alice", "from-backup", 1, 1),
                SavedCredential("c1", "https://example.com", "example.com", "bob", "bob-pw", 1, 1),
            ),
            RestoreMode.MERGE,
        )
        assertEquals(2, pw.result.size)
        assertEquals("mine", pw.result.first { it.username == "alice" }.password)
        assertEquals(2, pw.result.map { it.id }.toSet().size)

        val replaced = BackupMerge.passwords(listOf(mine), emptyList(), RestoreMode.REPLACE)
        assertTrue(replaced.result.isEmpty())
    }

    @Test
    fun site_permission_merge_keeps_current_decisions() {
        val existing = mapOf("a.example" to mapOf(SitePermission.CAMERA to PermissionDecision.BLOCK))
        val incoming = mapOf(
            "a.example" to mapOf(SitePermission.CAMERA to PermissionDecision.ALLOW, SitePermission.MIC to PermissionDecision.ALLOW),
            "b.example" to mapOf(SitePermission.LOCATION to PermissionDecision.BLOCK),
        )
        val merged = BackupMerge.sitePermissions(existing, incoming, RestoreMode.MERGE)
        assertEquals(PermissionDecision.BLOCK, merged["a.example"]?.get(SitePermission.CAMERA))
        assertEquals(PermissionDecision.ALLOW, merged["a.example"]?.get(SitePermission.MIC))
        assertEquals(PermissionDecision.BLOCK, merged["b.example"]?.get(SitePermission.LOCATION))
        assertEquals(incoming, BackupMerge.sitePermissions(existing, incoming, RestoreMode.REPLACE))
        assertEquals(setOf("x", "y"), BackupMerge.stringSet(listOf("x"), listOf("y"), RestoreMode.MERGE))
        assertEquals(setOf("y"), BackupMerge.stringSet(listOf("x"), listOf("y"), RestoreMode.REPLACE))
    }

    @Test
    fun imported_passwords_for_public_http_sites_are_dropped() {
        val p = sample().copy(
            passwords = listOf(
                SavedCredential("c1", "http://public.example", "public.example", "a", "pw", 1, 1),
                SavedCredential("c2", "https://ok.example", "ok.example", "a", "pw", 1, 1),
            ),
        )
        val decoded = BackupPayloadCodec.decode(BackupPayloadCodec.encode(p))
        assertEquals(listOf("https://ok.example"), decoded.passwords?.map { it.origin })
    }

    @Test
    fun history_merge_adds_missing_pages_and_replace_discards_existing() {
        val mine = listOf(HistoryEntry("https://a.example/", "A", 30L, 2))
        val backup = listOf(
            HistoryEntry("https://a.example/", "A from backup", 10L, 1),
            HistoryEntry("https://b.example/", "B", 20L, 1),
        )
        val merged = BackupMerge.history(mine, backup, RestoreMode.MERGE)
        assertEquals(listOf("https://a.example/", "https://b.example/"), merged.result.map { it.url })
        assertEquals("A", merged.result.first().title)
        assertEquals(1, merged.added)
        assertEquals(1, merged.skippedDuplicates)

        val replaced = BackupMerge.history(mine, backup, RestoreMode.REPLACE)
        assertEquals(listOf("https://b.example/", "https://a.example/"), replaced.result.map { it.url })
        assertEquals("A from backup", replaced.result.last().title)
    }

    private val scriptA = """
        // ==UserScript==
        // @name Alpha
        // @namespace test
        // @match https://a.example/*
        // ==/UserScript==
        console.log("a");
    """.trimIndent()

    private val scriptB = """
        // ==UserScript==
        // @name Beta
        // @namespace test
        // @match https://b.example/*
        // ==/UserScript==
        console.log("b");
    """.trimIndent()

    @Test
    fun userscript_extensions_export_round_trips_and_merge_keeps_installed() {
        val source = ExtensionRegistry()
        source.install(scriptA)
        source.install(scriptB)
        val exported = source.exportJson()
        val payload = sample().copy(userscriptExtensionsJson = exported)
        val back = BackupPayloadCodec.decode(BackupCrypto.decrypt(BackupCrypto.encrypt(BackupPayloadCodec.encode(payload), pass), pass))
        assertEquals(listOf("Alpha", "Beta"), ExtensionCodec.decode(back.userscriptExtensionsJson).extensions.map { it.name })
        assertEquals(3, back.count(BackupSection.USER_SCRIPTS)) // 1 simple script + 2 extensions

        val target = ExtensionRegistry()
        target.install(scriptA)
        assertEquals(1, target.restoreBackup(back.userscriptExtensionsJson!!, replace = false))
        assertEquals(listOf("Alpha", "Beta"), target.extensions.map { it.name })
        assertEquals(0, target.restoreBackup(back.userscriptExtensionsJson!!, replace = false))

        val fresh = ExtensionRegistry()
        fresh.install(scriptA)
        fresh.restoreBackup(ExtensionRegistry().exportJson(), replace = true)
        assertTrue(fresh.extensions.isEmpty())
    }

    @Test
    fun decrypt_round_trip_bytes_match() {
        val plain = BackupPayloadCodec.encode(sample())
        assertArrayEquals(plain, BackupCrypto.decrypt(BackupCrypto.encrypt(plain, pass), pass))
    }

    @Test
    fun my_rules_round_trip_in_settings_section_and_merge_appends_missing_lines() {
        val bytes = BackupPayloadCodec.encode(sample())
        val back = BackupPayloadCodec.decode(bytes)
        assertEquals("||mine.example^\nexample.com##.banner", back.adblockMyRules)
        assertTrue(BackupSection.SETTINGS in back.presentSections())
        // Only exported when the settings section is ticked.
        assertNull(sample().only(setOf(BackupSection.BOOKMARKS)).adblockMyRules)
        // A payload holding only My rules still counts as the settings section.
        val onlyRules = BackupPayload(adblockMyRules = "||x.example^")
        assertEquals(setOf(BackupSection.SETTINGS), onlyRules.presentSections())
        assertEquals("||x.example^", BackupPayloadCodec.decode(BackupPayloadCodec.encode(onlyRules)).adblockMyRules)

        val logic = com.victorious.browser.browser.privacy.MyRulesLogic
        val (merged, added) = logic.merge("||keep.example^\n||mine.example^", back.adblockMyRules!!, replace = false)
        assertEquals("||keep.example^\n||mine.example^\nexample.com##.banner", merged)
        assertEquals(1, added)
        val (replaced, _) = logic.merge("||keep.example^", back.adblockMyRules!!, replace = true)
        assertEquals(back.adblockMyRules, replaced)
    }
}
