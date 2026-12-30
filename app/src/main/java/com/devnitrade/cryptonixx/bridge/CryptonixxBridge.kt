package com.devnitrade.cryptonixx.bridge
import android.webkit.JavascriptInterface
import com.devnitrade.cryptonixx.TokenStore
import com.devnitrade.cryptonixx.UrlPolicy
import android.content.Context
/**
 * Minimal bridge, attached ONLY while the WebView shows the trusted
 * cryptonixx.vercel.app origin (see MainActivity WebViewClient), and every
 * method re-validates the current URL before acting.
 */
class CryptonixxBridge(
    private val context: Context,
    private val currentUrl: () -> String?,
    private val navigate: (String) -> Unit,
) {
    private fun trusted(): Boolean = UrlPolicy.isTrusted(currentUrl())

    /** Website calls this after login to associate the device token with UID. */
    @JavascriptInterface
    fun getFcmToken(): String = if (trusted()) TokenStore.read(context) ?: "" else ""

    @JavascriptInterface
    fun getPlatform(): String = if (trusted()) "android" else ""

    /** Trusted website asks native side to open a Cryptonixx URL. */
    @JavascriptInterface
    fun openUrl(url: String) {
        if (trusted() && UrlPolicy.isTrusted(url)) navigate(url)
    }
}
