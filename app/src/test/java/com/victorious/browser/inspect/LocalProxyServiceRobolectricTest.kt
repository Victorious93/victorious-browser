package com.victorious.browser.inspect

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.victorious.browser.certmgr.LocalCaProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Victorious Framework: local inspection proxy state under Robolectric.
 * Uses port 0 (OS-assigned) or a deliberately busy port, so no fixed port collisions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalProxyServiceRobolectricTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() = LocalProxyService.stop()

    @After
    fun tearDown() = LocalProxyService.stop()

    @Test
    fun stoppedStateHasNoRootAndNoSocketFactory() {
        assertFalse(LocalProxyService.isRunning.value)
        assertNull(LocalProxyService.activeRoot)
        assertNull(LocalProxyService.proxiedSocketFactory())
    }

    @Test
    fun startBindsLoopbackAndExposesThisInstallsRoot() {
        assertTrue(LocalProxyService.start(ctx, 0))
        assertTrue(LocalProxyService.isRunning.value)
        val port = LocalProxyService.port
        assertTrue("port=$port", port > 0)
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 2_000) }

        val root = LocalProxyService.activeRoot
        assertNotNull(root)
        assertEquals(LocalCaProvider.activeRootCert(ctx), root)
        assertNotNull(LocalProxyService.proxiedSocketFactory())
    }

    @Test
    fun startWhileRunningIsIdempotent() {
        assertTrue(LocalProxyService.start(ctx, 0))
        val port = LocalProxyService.port
        val root = LocalProxyService.activeRoot
        assertTrue(LocalProxyService.start(ctx, 0))
        assertEquals(port, LocalProxyService.port)
        assertEquals(root, LocalProxyService.activeRoot)
        assertTrue(LocalProxyService.isRunning.value)
    }

    @Test
    fun stopClearsRunningRootAndSocketFactory() {
        assertTrue(LocalProxyService.start(ctx, 0))
        val port = LocalProxyService.port
        LocalProxyService.stop()
        assertFalse(LocalProxyService.isRunning.value)
        assertNull(LocalProxyService.activeRoot)
        assertNull(LocalProxyService.proxiedSocketFactory())
        // stop is safe to repeat
        LocalProxyService.stop()
        assertFalse(LocalProxyService.isRunning.value)
        // port is released
        ServerSocket().use {
            it.reuseAddress = true
            it.bind(InetSocketAddress("127.0.0.1", port))
        }
    }

    @Test
    fun startOnBusyPortFailsAndLeavesServiceStopped() {
        ServerSocket().use { busy ->
            busy.bind(InetSocketAddress("127.0.0.1", 0))
            val ok = LocalProxyService.start(ctx, busy.localPort)
            assertFalse(ok)
            assertFalse(LocalProxyService.isRunning.value)
            assertNull(LocalProxyService.activeRoot)
        }
    }

    @Test
    fun restartAfterRegeneratingRootUsesTheNewRoot() {
        assertTrue(LocalProxyService.start(ctx, 0))
        val first = LocalProxyService.activeRoot!!
        LocalProxyService.stop()
        val regenerated = LocalCaProvider.persistRegenerated(ctx)
        assertNotEquals(first, regenerated)
        assertTrue(LocalProxyService.start(ctx, 0))
        assertEquals(regenerated, LocalProxyService.activeRoot)
    }
}
