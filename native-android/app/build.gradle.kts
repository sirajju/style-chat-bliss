plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "app.bliss.mobile"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "app.bliss.messenger.native.dev"
        // Optional public Android client identifiers. Never package a service-account key.
        val config = file("google-services.json")
        if (config.exists()) {
            val root = groovy.json.JsonSlurper().parse(config) as Map<*, *>
            val project = root["project_info"] as Map<*, *>
            val client = (root["client"] as List<*>).filterIsInstance<Map<*, *>>().single {
                val info = it["client_info"] as Map<*, *>
                (info["android_client_info"] as Map<*, *>)["package_name"] == applicationId
            }
            val key = (client["api_key"] as List<*>).first() as Map<*, *>
            resValue("string", "google_app_id", (client["client_info"] as Map<*, *>)["mobilesdk_app_id"] as String)
            resValue("string", "google_api_key", key["current_key"] as String)
            resValue("string", "project_id", project["project_id"] as String)
            resValue("string", "gcm_defaultSenderId", project["project_number"] as String)
        }
        // Optional: -PblissIdSuffix=.ux installs a side-by-side copy (separate data and device key).
        (project.findProperty("blissIdSuffix") as String?)?.let { applicationIdSuffix = it }
        minSdk = 26
        targetSdk = 35
        versionCode = 33
        versionName = "0.33-n33"
    }
    buildTypes {
        // Optimised, non-debuggable build: debuggable apps run interpreted, which made Compose lag.
        // Signed with the local debug key so it installs over the debug copy and keeps its data.
        getByName("release") {
            // R8 makes Compose noticeably faster and the APK smaller. Rules: proguard-rules.pro.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    sourceSets["main"].java.srcDir("../../shared/generated")
    sourceSets["test"].resources.srcDir("../../shared/protocol/crypto-test-vectors")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.crypto.tink:tink-android:1.18.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("io.github.webrtc-sdk:android:144.7559.15")
    implementation("com.google.firebase:firebase-messaging:24.1.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
