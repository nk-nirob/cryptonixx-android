plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// Firebase config is owner-provided. The app builds and runs the WebView
// without it; FCM activates once app/google-services.json is added.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
android {
    namespace = "com.devnitrade.cryptonixx"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.devnitrade.cryptonixx"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }
    buildTypes {
        release { isMinifyEnabled = false; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
    }
    packaging { resources { excludes += setOf("META-INF/kotlinx_coroutines_core.version", "META-INF/kotlinx_coroutines_android.version") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation(platform("com.google.firebase:firebase-bom:33.1.2"))
    implementation("com.google.firebase:firebase-messaging-ktx")
    implementation("com.google.firebase:firebase-analytics-ktx")
}
