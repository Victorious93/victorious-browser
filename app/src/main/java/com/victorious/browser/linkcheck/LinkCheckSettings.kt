package com.victorious.browser.linkcheck

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Link checker preferences. Online checks are off until the user taps, unless they turn on auto. */
class LinkCheckSettings private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("linkcheck_settings", Context.MODE_PRIVATE)

    private val _autoOnline = MutableStateFlow(prefs.getBoolean(KEY_AUTO, false))
    val autoOnline: StateFlow<Boolean> = _autoOnline.asStateFlow()

    private val _phishTank = MutableStateFlow(prefs.getBoolean(KEY_PT, true))
    val phishTank: StateFlow<Boolean> = _phishTank.asStateFlow()

    fun setAutoOnline(v: Boolean) { prefs.edit().putBoolean(KEY_AUTO, v).apply(); _autoOnline.value = v }
    fun setPhishTank(v: Boolean) { prefs.edit().putBoolean(KEY_PT, v).apply(); _phishTank.value = v }

    companion object {
        private const val KEY_AUTO = "auto_online"
        private const val KEY_PT = "phishtank"
        @Volatile private var instance: LinkCheckSettings? = null
        fun get(context: Context): LinkCheckSettings =
            instance ?: synchronized(this) { instance ?: LinkCheckSettings(context).also { instance = it } }
    }
}

/** Hands a link from the browser, a long-press or a share to the Check link screen. */
object LinkCheckHandoff {
    data class Request(val text: String, val privateMode: Boolean)

    private val _pending = MutableStateFlow<Request?>(null)
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    fun request(text: String, privateMode: Boolean = false) { _pending.value = Request(text, privateMode) }

    fun take(): Request? = _pending.value.also { _pending.value = null }
}

/** Recognizes the "Check link" share target (an activity-alias of MainActivity). Pure. */
object LinkCheckShare {
    const val ALIAS = "com.victorious.browser.CheckLinkShareTarget"
    const val ACTION_SEND = "android.intent.action.SEND"

    fun isCheckLinkShare(componentClass: String?, action: String?, type: String?): Boolean =
        componentClass == ALIAS && action == ACTION_SEND && type?.startsWith("text/") == true
}
