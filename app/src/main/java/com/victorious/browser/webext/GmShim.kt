package com.victorious.browser.webext

import org.json.JSONObject

/**
 * Builds the injected wrapper + tiny GM API shim for one extension.
 *
 * Real: GM_getValue / GM_setValue / GM_deleteValue / GM_listValues (via the
 * [ExtensionJsBridge] JS interface, scoped to the extension id and its @grant list),
 * GM_addStyle, GM_log, GM_info, unsafeWindow (= window; no sandbox isolation).
 * Stubbed: GM_xmlhttpRequest (logs + calls onerror — no cross-origin fetch),
 * GM_openInTab (window.open), GM_setClipboard (navigator.clipboard best-effort),
 * GM_registerMenuCommand (no-op), GM_notification (console). @require is NOT fetched.
 */
object GmShim {
    const val BRIDGE_NAME = "__victoriousGM"

    val SUPPORTED_GRANTS = setOf(
        "GM_getValue", "GM_setValue", "GM_deleteValue", "GM_listValues",
        "GM_addStyle", "GM_log", "GM_info", "unsafeWindow",
    )

    fun needsBridge(ext: Extension): Boolean = ext.grants.any { it in BRIDGE_GRANTS }
    private val BRIDGE_GRANTS = setOf("GM_getValue", "GM_setValue", "GM_deleteValue", "GM_listValues")

    /** JS string literal (JSON-quoted, also escapes `</` and U+2028/9). */
    fun q(s: String): String = JSONObject.quote(s).replace("</", "<\\/")
        .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

    /**
     * [guardPage] adds an in-page check used by document-start injection, where the
     * WebView can only limit scripts to origins, not to paths or paused sites:
     * top frame only, http/https only, not an internal host, site not paused,
     * and the URL passes @match / @include / @exclude (same rules as [UrlMatcher]).
     */
    fun wrap(ext: Extension, guardPage: Boolean = false, pausedHosts: Set<String> = emptySet()): String {
        val id = q(ext.id)
        val run = when (ext.runAt) {
            RunAt.DOCUMENT_IDLE -> "setTimeout(__vbRun,0);"
            else -> "__vbRun();"
        }
        return """
(function(){
var __id=$id;${if (guardPage) guardJs(ext, pausedHosts) else ""}var __g=window.__vbExtDone=window.__vbExtDone||{};
var __k=__id+'@'+location.href;if(__g[__k])return;__g[__k]=1;
var __B=window.$BRIDGE_NAME;var __N=${q(ext.name)};
function __vbRun(){
var unsafeWindow=window;
var GM_info={script:{name:__N,version:${q(ext.version)},namespace:${q(ext.namespace)}},scriptHandler:'Victorious',version:'1'};
function GM_log(){try{console.log.apply(console,['['+__N+']'].concat([].slice.call(arguments)));}catch(e){}}
function GM_getValue(k,d){try{var r=__B?__B.getValue(__id,String(k)):null;return r==null?d:JSON.parse(r);}catch(e){return d;}}
function GM_setValue(k,v){try{if(__B)__B.setValue(__id,String(k),JSON.stringify(v===undefined?null:v));}catch(e){}}
function GM_deleteValue(k){try{if(__B)__B.deleteValue(__id,String(k));}catch(e){}}
function GM_listValues(){try{return __B?JSON.parse(__B.listValues(__id)):[];}catch(e){return [];}}
function GM_addStyle(css){var s=document.createElement('style');s.textContent=String(css);(document.head||document.documentElement).appendChild(s);return s;}
function GM_openInTab(u){try{return window.open(u,'_blank');}catch(e){}}
function GM_setClipboard(t){try{navigator.clipboard.writeText(String(t));}catch(e){}}
function GM_registerMenuCommand(){return 0;}
function GM_notification(d){GM_log('notification',typeof d==='string'?d:(d&&d.text));}
function GM_xmlhttpRequest(o){GM_log('GM_xmlhttpRequest is not supported in Victorious');try{o&&o.onerror&&o.onerror({error:'unsupported'});}catch(e){}}
var GM={getValue:function(k,d){return Promise.resolve(GM_getValue(k,d));},setValue:function(k,v){return Promise.resolve(GM_setValue(k,v));},deleteValue:function(k){return Promise.resolve(GM_deleteValue(k));},listValues:function(){return Promise.resolve(GM_listValues());},addStyle:GM_addStyle,info:GM_info,log:GM_log};
try{
${ext.source}
}catch(e){try{console.error('['+__N+'] error',e);}catch(_){}}
}
$run
})();
""".trimStart()
    }

    private fun jsonArr(l: Collection<String>): String =
        org.json.JSONArray().also { a -> l.forEach { a.put(it) } }.toString()

    private const val JS_SPECIALS = ".+?^$(){}|[]\\/"

    private fun escapeJsRegex(c: Char): String = if (c in JS_SPECIALS) "\\$c" else c.toString()

    private fun escapeJsRegexStr(t: String) = t.map { escapeJsRegex(it) }.joinToString("")

    private fun globToJsRegex(glob: String): String =
        "^" + glob.map { if (it == '*') "[\\s\\S]*" else escapeJsRegex(it) }.joinToString("") + "$"

    /** JS boolean expression for one @match pattern, or "false" when the pattern is invalid. */
    internal fun matchPatternJs(pattern: String): String {
        val p = pattern.trim()
        if (p == "<all_urls>") return "true"
        val m = Regex("^(\\*|https?|file|ftp|wss?)://(\\*|\\*\\.([^/*]+)|([^/*]+))?(/.*)$").matchEntire(p) ?: return "false"
        val scheme = m.groupValues[1]
        val hostRaw = m.groupValues[2]
        val wild = m.groupValues[3]
        val exact = m.groupValues[4]
        val path = m.groupValues[5]
        val schemeRe = if (scheme == "*") "https?" else escapeJsRegexStr(scheme)
        val hostRe = when {
            hostRaw.isEmpty() -> ""
            hostRaw == "*" -> "[^/]*"
            wild.isNotEmpty() -> "(?:[^/]*\\.)?" + escapeJsRegexStr(wild.lowercase())
            else -> escapeJsRegexStr(exact.lowercase())
        }
        val pathRe = path.map { if (it == '*') "[\\s\\S]*" else escapeJsRegex(it) }.joinToString("")
        val re = "^$schemeRe://$hostRe(?::\\d+)?$pathRe$"
        return "new RegExp(${q(re)},'i').test(__u)"
    }

    /** JS boolean expression for one @include / @exclude rule, mirroring [UrlMatcher.matchesRule]. */
    internal fun includeRuleJs(rule: String): String {
        val r = rule.trim()
        if (r == "*") return "true"
        if (r.length >= 2 && r.startsWith("/")) {
            val last = r.lastIndexOf('/')
            if (last > 0) {
                val flags = r.substring(last + 1)
                if (flags.all { it in "igm" }) {
                    val f = if ('i' in flags) "i" else ""
                    return "(function(){try{return new RegExp(${q(r.substring(1, last))},'$f').test(__u);}catch(e){return false;}})()"
                }
            }
        }
        if (MatchPattern.isValid(r)) return matchPatternJs(r)
        return "new RegExp(${q(globToJsRegex(r))}).test(__u)"
    }

    private fun anyJs(parts: List<String>): String = if (parts.isEmpty()) "false" else parts.joinToString("||", "(", ")")

    internal fun guardJs(ext: Extension, pausedHosts: Set<String>): String {
        val inc = anyJs(ext.matches.map { matchPatternJs(it) } + ext.includes.map { includeRuleJs(it) })
        val exc = anyJs(ext.excludes.map { includeRuleJs(it) })
        return "try{if(window.top!==window)return;" +
            "var __p=location.protocol;if(__p!=='http:'&&__p!=='https:')return;" +
            "var __h=location.hostname.toLowerCase();" +
            "if(__h==='victorious.local'||__h==='appassets.androidplatform.net')return;" +
            "if(${jsonArr(pausedHosts.map { it.lowercase() })}.indexOf(__h)>=0)return;" +
            "var __u=location.href.split('#')[0];" +
            "if($exc)return;if(!($inc))return;}catch(e){return;}\n"
    }
}
