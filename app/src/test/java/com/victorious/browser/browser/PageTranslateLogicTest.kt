package com.victorious.browser.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PageTranslateLogicTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(BrowserPrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        BrowserPrefs.resetForTest()
    }

    @After
    fun tearDown() {
        BrowserPrefs.resetForTest()
    }

    @Test
    fun classifiesPublicVsLocalMeshAndNonHttpUrls() {
        assertEquals(PageTranslateLogic.UrlExposure.PUBLIC_WEB, PageTranslateLogic.classifyUrl("https://example.com/article"))
        assertEquals(PageTranslateLogic.UrlExposure.PUBLIC_WEB, PageTranslateLogic.classifyUrl("http://news.ycombinator.com/"))

        val blockedLocal = listOf(
            "http://localhost:8080/panel",
            "http://127.0.0.1:9000/",
            "http://[::1]:8080/",
            "http://10.0.0.5/admin",
            "http://172.16.4.2/ui",
            "http://192.168.1.1/",
            "http://100.64.0.12:8080/headscale",
            "http://100.127.255.1/",
            "http://node.ts.net/dashboard",
            "http://printer.local/",
            "http://service.internal/status",
            "http://headscale/",
            "http://[fd7a:115c:a1e0::1]/",
        )
        for (url in blockedLocal) {
            assertEquals("Expected LOCAL_OR_MESH for $url", PageTranslateLogic.UrlExposure.LOCAL_OR_MESH, PageTranslateLogic.classifyUrl(url))
            assertNull("Must block Google Translate URL for $url", PageTranslateLogic.buildGoogleTranslateUrl(url, "en"))
        }

        for (url in listOf("file:///sdcard/page.html", "about:blank", "content://app/doc", "data:text/html,hi")) {
            assertEquals("Expected NON_HTTP for $url", PageTranslateLogic.UrlExposure.NON_HTTP, PageTranslateLogic.classifyUrl(url))
            assertNull("Must block Google Translate URL for $url", PageTranslateLogic.buildGoogleTranslateUrl(url, "en"))
        }
    }

    @Test
    fun buildsGoogleTranslateUrlForPublicWebPages() {
        val url = PageTranslateLogic.buildGoogleTranslateUrl("https://fr.wikipedia.org/wiki/Bonjour?a=1", "es")
        assertNotNull(url)
        assertTrue(url!!.startsWith("https://translate.google.com/translate?sl=auto&tl=es&u="))
        assertTrue(url.contains("fr.wikipedia.org"))
    }

    @Test
    fun validatesCustomLibreTranslateUrl() {
        assertEquals("", PageTranslateLogic.validateCustomLibreTranslateUrl("   "))
        assertEquals("http://100.64.0.5:5000", PageTranslateLogic.validateCustomLibreTranslateUrl("http://100.64.0.5:5000/"))
        assertEquals("https://translate.myfleet.example", PageTranslateLogic.validateCustomLibreTranslateUrl("https://translate.myfleet.example/"))
        assertNull(PageTranslateLogic.validateCustomLibreTranslateUrl("ftp://example.com"))
        assertNull(PageTranslateLogic.validateCustomLibreTranslateUrl("not a url"))
    }

    @Test
    fun buildsAndParsesLibreTranslateJson() {
        val req = PageTranslateLogic.buildLibreTranslateRequestJson("Bonjour le monde", "zh-CN")
        assertTrue(req.contains(""""target":"zh""""))
        assertTrue(req.contains(""""source":"auto""""))
        assertTrue(req.contains("Bonjour le monde"))

        val ok = PageTranslateLogic.parseLibreTranslateResponse("""{"translatedText":"Hello world"}""")
        assertTrue(ok.isSuccess)
        assertEquals("Hello world", ok.getOrNull())

        val err = PageTranslateLogic.parseLibreTranslateResponse("""{"error":"Language not supported"}""")
        assertTrue(err.isFailure)
        assertTrue(err.exceptionOrNull()!!.message!!.contains("Language not supported"))

        val bad = PageTranslateLogic.parseLibreTranslateResponse("not json")
        assertTrue(bad.isFailure)
    }

    @Test
    fun decodesEvaluateJavascriptStringResults() {
        assertEquals("Hello\nWorld", PageTranslateLogic.decodeJsStringResult(""""Hello\nWorld""""))
        assertEquals("", PageTranslateLogic.decodeJsStringResult("null"))
        assertEquals("", PageTranslateLogic.decodeJsStringResult(null))
    }

    @Test
    fun browserPrefsPersistsTranslateSettings() {
        val prefs = BrowserPrefs.get(context)
        assertEquals("en", prefs.translateTargetLang.value)
        assertEquals("", prefs.customTranslateUrl.value)

        prefs.setTranslateTargetLang("ja")
        prefs.setCustomTranslateUrl("http://100.64.1.2:5000/")

        BrowserPrefs.resetForTest()
        val reloaded = BrowserPrefs.get(context)
        assertEquals("ja", reloaded.translateTargetLang.value)
        assertEquals("http://100.64.1.2:5000", reloaded.customTranslateUrl.value)
    }
}
