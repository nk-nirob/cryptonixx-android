package com.devnitrade.cryptonixx
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebSettings
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.devnitrade.cryptonixx.bridge.CryptonixxBridge
import com.devnitrade.cryptonixx.notifications.NotificationHelper
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
class MainActivity : ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var loadingView: LinearLayout
    private lateinit var errorView: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var offlineView: LinearLayout
    private var pageLoaded = false
    private var pendingUrl: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private var connectivityCallback: ConnectivityManager.NetworkCallback? = null
    private var bridgeAttached = false
    private var pausedAtMs = 0L
    private var lastPath: String? = null
    private var loginReloadAtMs = 0L
    private var swPurgedThisProcess = false
    private var mirrorClearedThisProcess = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        webView = findViewById(R.id.web_view)
        loadingView = findViewById(R.id.loading_view)
        errorView = findViewById(R.id.error_view)
        progress = findViewById(R.id.progress)
        offlineView = findViewById(R.id.offline_view)
        findViewById<Button>(R.id.retry_button).setOnClickListener { retryLoad() }
        findViewById<Button>(R.id.offline_retry_button).setOnClickListener { retryLoad() }
        setupWebView()
        requestNotificationPermission()
        fetchFcmToken()
        val target = UrlPolicy.safeTarget(intent?.getStringExtra(NotificationHelper.EXTRA_URL))
        pendingUrl = target
        registerConnectivity()
        if (!isOnline()) showOffline()
        else loadPending() // never restore a stale page: fresh shell every app start, session lives in cookies/storage
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (webView.canGoBack()) webView.goBack() else finish() }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Notification tap while app is open: navigate the existing WebView.
        pendingUrl = UrlPolicy.safeTarget(intent.getStringExtra(NotificationHelper.EXTRA_URL))
        if (isOnline()) loadPending() else showOffline()
    }

    override fun onPause() { super.onPause(); pausedAtMs = System.currentTimeMillis(); CookieManager.getInstance().flush() }
    override fun onResume() {
        super.onResume(); webView.onResume()
        // WebView timers/listeners stall in background; a long-backgrounded
        // page can show a stale balance. Fresh-load on return (session kept).
        if (pausedAtMs > 0 && System.currentTimeMillis() - pausedAtMs > 60_000 && isOnline() && pageLoaded) {
            webView.clearCache(true); pageLoaded = false; pendingUrl = UrlPolicy.safeTarget(webView.url); loadPending()
        }
        pausedAtMs = 0
    }

    private fun setupWebView() {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)
        webView.clearCache(true) // HTTP cache only; cookies/localStorage/auth untouched
        webView.settings.apply {
            cacheMode = WebSettings.LOAD_NO_CACHE
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            userAgentString = userAgentString + " CryptonixxAndroid/1.0"
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return true
                // External links open inside the WebView (owner policy);
                // unsafe schemes are rejected outright.
                return !UrlPolicy.isLoadable(url)
            }
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                syncBridge(url)
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                pageLoaded = true
                handler.removeCallbacksAndMessages(null)
                loadingView.visibility = View.GONE
                offlineView.visibility = View.GONE
                errorView.visibility = View.GONE
                syncBridge(url)
                if (UrlPolicy.isTrusted(url)) { announceTokenToPage(); purgeServiceWorkerOnce(); reloadAfterLogin(url)
                    // Already-logged-in app start: drop stale account mirror
                    // once so balance hydrates from server, not localStorage.
                    val p = try { Uri.parse(url).path ?: "" } catch (e: Exception) { "" }
                    if (!mirrorClearedThisProcess && p.startsWith("/trade")) { mirrorClearedThisProcess = true; clearAccountMirrorThenReload() }
                }
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    loadingView.visibility = View.GONE
                    if (!isOnline()) showOffline() else errorView.visibility = View.VISIBLE
                }
            }
        }
    }


    /** A service worker from an older bundle can serve a stale shell in
     *  WebView long after the website updated. Unregister + drop its caches
     *  once per process, then reload fresh (guarded, no loop). */
    private fun purgeServiceWorkerOnce() {
        if (swPurgedThisProcess) return; swPurgedThisProcess = true
        webView.evaluateJavascript(
            "(async()=>{try{if(!('serviceWorker' in navigator))return 'none';" +
            "const regs=await navigator.serviceWorker.getRegistrations();" +
            "const had=!!navigator.serviceWorker.controller||regs.length>0;" +
            "await Promise.all(regs.map(r=>r.unregister()));" +
            "if(window.caches){const ks=await caches.keys();await Promise.all(ks.map(k=>caches.delete(k)));}" +
            "return had?'purged':'clean';}catch(e){return 'err';}})()",
        ) { result -> if (result?.contains("purged") == true) { webView.clearCache(true); webView.reload() } }
    }
    /** Login transition inside WebView: the website keeps a local account
     *  mirror (balance/history) in localStorage under
     *  'nk-trader:firestore-account:{uid}'. In Android WebView that mirror
     *  survives across logins and can hydrate a stale balance while the
     *  trades listener (server) shows fresh history — exactly NIrob's
     *  app-only balance bug. Clear ONLY the account-mirror/sync keys on the
     *  trusted origin (Firebase auth keys untouched, session preserved),
     *  then reload so balance hydrates from the server. */
    private fun clearAccountMirrorThenReload() {
        webView.evaluateJavascript(
            "(function(){try{var p=['nk-trader:firestore-account:','cryptonixx:sync-quota-backoff','cryptonixx:sync-diagnostic'];" +
            "var ks=[];for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);" +
            "if(k&&p.some(function(x){return k.indexOf(x)===0;}))ks.push(k);}" +
            "ks.forEach(function(k){localStorage.removeItem(k);});return ks.length;}catch(e){return -1;}})()",
        ) { webView.clearCache(true); webView.reload() }
    }
    private fun reloadAfterLogin(url: String?) {
        val path = try { Uri.parse(url).path ?: "" } catch (e: Exception) { "" }
        val wasAuth = lastPath?.let { it.contains("signin") || it.contains("login") || it.contains("signup") } == true
        val nowApp = path.startsWith("/trade") || path == "/" || path.isEmpty()
        lastPath = path
        if (wasAuth && nowApp && System.currentTimeMillis() - loginReloadAtMs > 15_000) {
            loginReloadAtMs = System.currentTimeMillis(); clearAccountMirrorThenReload()
        }
    }
    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    private fun showOffline() {
        loadingView.visibility = View.GONE
        errorView.visibility = View.GONE
        offlineView.visibility = View.VISIBLE
    }
    private fun loadPending() {
        offlineView.visibility = View.GONE
        errorView.visibility = View.GONE
        if (!pageLoaded) loadingView.visibility = View.VISIBLE
        val url = pendingUrl
        if (url != null) webView.loadUrl(url) else webView.reload()
        // Slow/unstable connection: never endless loading.
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (!pageLoaded) { if (!isOnline()) showOffline() else { loadingView.visibility = View.GONE; errorView.visibility = View.VISIBLE } }
        }, 25000)
    }
    private fun retryLoad() {
        if (!isOnline()) { showOffline(); return }
        pageLoaded = false
        loadPending()
    }
    private fun registerConnectivity() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread { if (offlineView.visibility == View.VISIBLE) retryLoad() }
            }
            override fun onLost(network: Network) {
                runOnUiThread { if (!pageLoaded && !isOnline()) showOffline() }
            }
        }
        connectivityCallback = callback
        cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
    }
    override fun onDestroy() {
        connectivityCallback?.let { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** Bridge exists only on the trusted origin. */
    private fun syncBridge(url: String?) {
        val trusted = UrlPolicy.isTrusted(url)
        if (trusted && !bridgeAttached) {
            webView.addJavascriptInterface(
                CryptonixxBridge(this, { webView.url }) { target -> runOnUiThread { webView.loadUrl(target) } },
                "CryptonixxAndroid",
            )
            bridgeAttached = true
        } else if (!trusted && bridgeAttached) {
            webView.removeJavascriptInterface("CryptonixxAndroid")
            bridgeAttached = false
        }
    }

    /** Hand the FCM token to the trusted website (it associates it with the
     *  signed-in Firebase UID; guests keep it for installed-device pushes). */
    private fun announceTokenToPage() {
        val token = TokenStore.read(this) ?: return
        val safe = token.replace("\\", "").replace("'", "")
        webView.evaluateJavascript(
            "window.dispatchEvent(new CustomEvent('cryptonixx-fcm-token',{detail:{token:'$safe',platform:'android'}}));",
            null,
        )
    }

    private fun fetchFcmToken() {
        // Without google-services.json Firebase is not initialized; the
        // WebView still works and FCM activates once the file is added.
        if (FirebaseApp.getApps(this).isEmpty()) return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            TokenStore.save(this, token)
            if (UrlPolicy.isTrusted(webView.url)) announceTokenToPage()
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }
}
