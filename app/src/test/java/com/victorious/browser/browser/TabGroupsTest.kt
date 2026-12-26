package com.victorious.browser.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabGroupsTest {

    private fun storeWithSeqIds(): TabStore {
        var next = 1
        return TabStore(idGenerator = { "id-${next++}" })
    }

    @Test
    fun createRenameRecolorAndCollapseGroup() {
        val store = storeWithSeqIds()
        val g = store.createGroup("  Recon  ", TabGroupColor.MAGENTA)
        assertEquals("Recon", g.name)
        assertEquals(TabGroupColor.MAGENTA, g.color)
        assertFalse(g.collapsed)
        assertEquals(1, store.groups.value.size)

        assertTrue(store.renameGroup(g.id, "Targets"))
        assertEquals("Targets", store.getGroup(g.id)?.name)
        assertFalse(store.renameGroup(g.id, "   "))
        assertFalse(store.renameGroup("missing", "X"))

        assertTrue(store.recolorGroup(g.id, TabGroupColor.EMERALD))
        assertEquals(TabGroupColor.EMERALD, store.getGroup(g.id)?.color)

        assertTrue(store.toggleGroupCollapsed(g.id))
        assertTrue(store.getGroup(g.id)!!.collapsed)
        assertTrue(store.toggleGroupCollapsed(g.id))
        assertFalse(store.getGroup(g.id)!!.collapsed)
    }

    @Test
    fun blankGroupNameGetsFallbackName() {
        val store = storeWithSeqIds()
        val g = store.createGroup("   ", TabGroupColor.CYAN)
        assertEquals("Group 1", g.name)
    }

    @Test
    fun assignMoveUngroupAndDeleteGroupKeepsTabsOpen() {
        val store = storeWithSeqIds()
        val t1 = store.openTab("https://one.example", title = "One")
        val t2 = store.openTab("https://two.example", title = "Two")
        val g1 = store.createGroup("Work", TabGroupColor.CYAN, initialTabIds = listOf(t1))
        val g2 = store.createGroup("Docs", TabGroupColor.VIOLET)

        assertEquals(g1.id, store.get(t1)?.groupId)
        assertNull(store.get(t2)?.groupId)
        assertEquals(listOf(t1), store.tabsInGroup(g1.id).map { it.id })

        // Assign t2 to g1, then move t1 to g2
        assertTrue(store.assignTabToGroup(t2, g1.id))
        assertTrue(store.assignTabToGroup(t1, g2.id))
        assertEquals(g2.id, store.get(t1)?.groupId)
        assertEquals(g1.id, store.get(t2)?.groupId)

        // Ungroup t2
        assertTrue(store.ungroupTab(t2))
        assertNull(store.get(t2)?.groupId)

        // Delete g2 -> t1 stays open and becomes ungrouped
        assertTrue(store.deleteGroup(g2.id))
        assertNull(store.getGroup(g2.id))
        assertEquals(2, store.count)
        assertNull(store.get(t1)?.groupId)
        assertFalse(store.deleteGroup(g2.id))
    }

    @Test
    fun privateTabsStayIsolatedFromGroups() {
        val store = storeWithSeqIds()
        val g = store.createGroup("Normal", TabGroupColor.CYAN)
        val normalId = store.openTab("https://normal.example", groupId = g.id)
        val privId = store.openTab("https://secret.example", incognito = true, groupId = g.id)

        assertEquals(g.id, store.get(normalId)?.groupId)
        assertNull(store.get(privId)?.groupId)

        // Direct assignment rejected
        assertFalse(store.assignTabToGroup(privId, g.id))
        assertNull(store.get(privId)?.groupId)

        // createGroup with private tab in initialTabIds ignores private tab
        val g2 = store.createGroup("Second", TabGroupColor.AMBER, initialTabIds = listOf(privId, normalId))
        assertNull(store.get(privId)?.groupId)
        assertEquals(g2.id, store.get(normalId)?.groupId)
        assertEquals(listOf(normalId), store.tabsInGroup(g2.id).map { it.id })

        // Restore sanitizes any private tab claiming a groupId
        store.restore(
            tabs = listOf(
                BrowserTab(id = "p1", title = "Priv", url = "https://priv.example", incognito = true, groupId = g2.id),
                BrowserTab(id = "n1", title = "Norm", url = "https://norm.example", incognito = false, groupId = g2.id),
            ),
            activeId = "n1",
            groups = listOf(g2),
        )
        assertNull(store.get("p1")?.groupId)
        assertEquals(g2.id, store.get("n1")?.groupId)
    }

    @Test
    fun sessionPersistenceRoundTripPreservesGroupsAndDropsPrivateTabs() {
        val g1 = TabGroup(id = "g1", name = "Mesh", color = TabGroupColor.CYAN, collapsed = false)
        val g2 = TabGroup(id = "g2", name = "Panels", color = TabGroupColor.CORAL, collapsed = true)
        val tabs = listOf(
            BrowserTab(id = "t1", title = "Headscale", url = "https://headscale.example", groupId = "g1"),
            BrowserTab(id = "t2", title = "Notes", url = "https://notes.example", groupId = null),
            BrowserTab(id = "t3", title = "Secret", url = "https://secret.example", incognito = true, groupId = "g1"),
        )

        val snap = TabSessionLogic.snapshot(tabs, activeId = "t1", groups = listOf(g1, g2))
        val encoded = TabSessionLogic.encode(snap)
        val decoded = TabSessionLogic.decode(encoded)

        val (restoredTabs, restoredActive) = TabSessionLogic.toBrowserTabs(decoded)
        val restoredGroups = TabSessionLogic.toTabGroups(decoded)

        assertEquals(2, restoredTabs.size)
        assertEquals("t1", restoredActive)
        assertEquals("g1", restoredTabs[0].groupId)
        assertNull(restoredTabs[1].groupId)
        assertEquals(2, restoredGroups.size)
        assertEquals(g1, restoredGroups[0])
        assertEquals(g2, restoredGroups[1])
    }

    @Test
    fun legacySessionJsonWithoutGroupsDecodesCleanly() {
        val legacyJson = """{"tabs":[{"id":"t1","url":"https://example.com","title":"Ex"}],"activeId":"t1"}"""
        val decoded = TabSessionLogic.decode(legacyJson)
        assertEquals(1, decoded.tabs.size)
        assertNull(decoded.tabs[0].groupId)
        assertTrue(decoded.groups.isEmpty())
    }
}
