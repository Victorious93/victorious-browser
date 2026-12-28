package com.victorious.browser.browser

import android.content.Context
import android.webkit.WebView
import com.victorious.browser.reader.ReaderMode
import java.io.File

/**
 * Saves the current page for offline reading:
 *  1. the full page as a WebView web archive (MHTML) via [WebView.saveWebArchive];
 *  2. a plain-text snapshot from the existing reader-mode extraction (Readability.js), if the
 *     page has an article.
 *
 * Files go to app-private storage ([ReadingListStore.offlineDir]). One page's copy is capped at
 * [ReadingListLogic.MAX_OFFLINE_BYTES]; anything bigger is deleted and reported as too large.
 * Callers must run [ReadingListLogic.guard] first (internal pages / private tabs).
 */
object OfflinePageSaver {

    sealed class Result {
        data class Saved(val archive: String?, val text: String?, val bytes: Long) : Result()
        object TooLarge : Result()
        object Failed : Result()
    }

    fun save(context: Context, webView: WebView, pageUrl: String, onDone: (Result) -> Unit) {
        val store = ReadingListStore.get(context)
        val dir = store.offlineDir
        val base = ReadingListLogic.fileBaseFor(pageUrl)
        val archiveName = "$base.mht"
        val textName = "$base.txt"
        val archiveFile = File(dir, archiveName)
        val tmpArchive = File(dir, "$base.mht.tmp")
        tmpArchive.delete()
        val tmpText = File(dir, "$base.txt.tmp")
        tmpText.delete()

        fun finish(savedArchive: Boolean) {
            extractText(context, webView) { snapshot ->
                val textFile = File(dir, textName)
                var textOk = false
                if (!snapshot.isNullOrBlank()) {
                    textOk = runCatching { tmpText.writeText(snapshot, Charsets.UTF_8) }.isSuccess
                }
                if (!textOk) tmpText.delete()
                var archiveOk = savedArchive
                if (!archiveOk) tmpArchive.delete()
                // Size check before touching any older copy, so a too-big re-save keeps the old one.
                val newBytes = (if (archiveOk) tmpArchive.length() else 0L) + (if (textOk) tmpText.length() else 0L)
                if ((archiveOk || textOk) && !ReadingListLogic.withinSizeCap(newBytes)) {
                    tmpArchive.delete()
                    // Drop the new text snapshot too; an older saved copy (if any) is kept as is.
                    tmpText.delete()
                    onDone(Result.TooLarge)
                    return@extractText
                }
                // Swap in the new text snapshot (or drop an older one if this save has none).
                textFile.delete()
                if (textOk && !tmpText.renameTo(textFile)) textOk = false
                if (archiveOk) {
                    // Replace any older copy only after the new one is written and checked.
                    archiveFile.delete()
                    if (!tmpArchive.renameTo(archiveFile)) archiveOk = false
                }
                val haveArchive = archiveOk && archiveFile.isFile
                val bytes = (if (haveArchive) archiveFile.length() else 0L) + (if (textOk) textFile.length() else 0L)
                when {
                    !haveArchive && !textOk -> onDone(Result.Failed)
                    !ReadingListLogic.withinSizeCap(bytes) -> {
                        if (haveArchive) archiveFile.delete()
                        if (textOk) textFile.delete()
                        onDone(Result.TooLarge)
                    }
                    else -> onDone(Result.Saved(if (haveArchive) archiveName else null, if (textOk) textName else null, bytes))
                }
            }
        }

        try {
            webView.saveWebArchive(tmpArchive.absolutePath, false) { path -> finish(path != null && tmpArchive.isFile && tmpArchive.length() > 0L) }
        } catch (_: Throwable) {
            finish(false)
        }
    }

    private fun extractText(context: Context, webView: WebView, cb: (String?) -> Unit) {
        try {
            val source = context.applicationContext.assets.open("readability.js").use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            webView.evaluateJavascript(ReaderMode.buildExtractionScript(source)) { raw ->
                val article = ReaderMode.parseExtractionResult(raw)
                val text = article?.let {
                    val body = ReadingListLogic.htmlToText(it.contentHtml)
                    if (body.isBlank()) null else listOf(it.title, it.byline, body).filter { p -> p.isNotBlank() }.joinToString("\n\n")
                }
                cb(text)
            }
        } catch (_: Throwable) {
            cb(null)
        }
    }
}
