package com.devnitrade.cryptonixx
import android.net.Uri
/** Only the trusted Cryptonixx origin may use the JS bridge / deep links. */
object UrlPolicy {
    const val TRUSTED_HOST = "cryptonixx.vercel.app"
    const val HOME_URL = "https://cryptonixx.vercel.app/trade"
    fun isTrusted(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = try { Uri.parse(url) } catch (e: Exception) { return false }
        return uri.scheme == "https" && uri.host == TRUSTED_HOST
    }
    /** Notification/deep-link target: trusted URL or the Trade home. */
    fun safeTarget(url: String?): String = if (isTrusted(url)) url!! else HOME_URL
    /** Schemes the WebView may load; everything else is rejected. */
    fun isLoadable(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val scheme = try { Uri.parse(url).scheme } catch (e: Exception) { null }
        return scheme == "https" || scheme == "http" || scheme == "about" || scheme == "data" || scheme == "blob"
    }
}
