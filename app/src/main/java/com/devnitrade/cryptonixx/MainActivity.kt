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
        else if (savedInstanceState == null) loadPending() else { webView.restoreState(savedInstanceState); pageLoaded = true }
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

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); webView.saveState(outState) }
    override fun onPause() { super.onPause(); CookieManager.getInstance().flush() }

    private fun setupWebView() {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)
        webView.settings.apply {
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
                if (UrlPolicy.isTrusted(url)) announceTokenToPage()
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    loadingView.visibility = View.GONE
                    if (!isOnline()) showOffline() else errorView.visibility = View.VISIBLE
                }
            }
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
