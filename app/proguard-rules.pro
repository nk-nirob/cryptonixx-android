# WebView JavaScript bridge must keep its annotated methods.
-keepclassmembers class com.devnitrade.cryptonixx.bridge.** { @android.webkit.JavascriptInterface <methods>; }
