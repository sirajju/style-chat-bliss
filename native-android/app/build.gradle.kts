import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

// Release signing: native-android/keystore.properties (never committed) names the key.
// Without it, release builds fall back to the debug key so development needs no setup.
val signing = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}
// -PblissProduction: the public app (its own id, signed with the release key, with the public server built in).
val production = project.hasProperty("blissProduction")

android {
    namespace = "app.bliss.mobile"
    signingConfigs {
        if (signing != null) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = if (production) "app.bliss.messenger" else "app.bliss.messenger.native.dev"
        // The server a fresh install connects to. Empty: the person types their own.
        buildConfigField("String", "DEFAULT_SERVER",
            "\"" + ((project.findProperty("blissServer") as String?) ?: if (production) "https://chat.sirajudheen.dev" else "") + "\"")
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
        versionCode = 82
        versionName = "1.0.38"
        manifestPlaceholders["appLabel"] = if (production) "Bliss" else "Bliss Dev"
        // Only the public app updates itself; dev copies are installed by hand.
        buildConfigField("boolean", "AUTO_UPDATE", production.toString())
    }
    buildTypes {
        // Optimised, non-debuggable build: debuggable apps run interpreted, which made Compose lag.
        // Signed with the local debug key so it installs over the debug copy and keeps its data.
        getByName("release") {
            // R8 makes Compose noticeably faster and the APK smaller. Rules: proguard-rules.pro.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            check(!production || signing != null) { "A production build needs native-android/keystore.properties" }
            signingConfig = signingConfigs.getByName(if (production && signing != null) "release" else "debug")
        }
    }
    // -PblissAbiSplits: also one smaller APK per processor (for GitHub releases). The universal APK,
    // which the app's own updater downloads, runs on all of them.
    splits {
        abi {
            isEnable = project.hasProperty("blissAbiSplits")
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets["main"].java.srcDir("../../shared/generated")
    sourceSets["test"].resources.srcDir("../../shared/protocol/crypto-test-vectors")
}

// The hand recogniser (MediaPipe) reports usage statistics to Google by itself. Bliss doesn't: the factory behind them
// is rewritten here to hand out the library's own logger that does nothing, so the one that reports is never made.
abstract class SilentMediaPipe : com.android.build.api.instrumentation.AsmClassVisitorFactory<com.android.build.api.instrumentation.InstrumentationParameters.None> {
    override fun isInstrumentable(classData: com.android.build.api.instrumentation.ClassData) =
        classData.className == "com.google.mediapipe.tasks.core.logging.TasksStatsLoggerFactory"
    override fun createClassVisitor(classContext: com.android.build.api.instrumentation.ClassContext, nextClassVisitor: org.objectweb.asm.ClassVisitor) =
        object : org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?): org.objectweb.asm.MethodVisitor =
                object : org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
                    override fun visitMethodInsn(opcode: Int, owner: String, method: String, type: String, isInterface: Boolean) {
                        val quiet = "com/google/mediapipe/tasks/core/logging/TasksStatsDummyLogger"
                        if (name == "create" && method == "create") super.visitMethodInsn(opcode, quiet, method, type.substringBeforeLast(")") + ")L$quiet;", isInterface)
                        else super.visitMethodInsn(opcode, owner, method, type, isInterface)
                    }
                }
        }
}
androidComponents.onVariants { variant ->
    // -PblissEmulator keeps it for the emulator too: the only way to try the shrunk app without a phone.
    // Released only for 64-bit phones, where it adds 10 MB; on others the effects aren't offered (handsAble in HandEffects.kt).
    if (variant.buildType == "release") listOfNotNull("armeabi-v7a", "x86", "x86_64".takeUnless { project.hasProperty("blissEmulator") }).forEach {
        variant.packaging.jniLibs.excludes.add("lib/$it/libmediapipe_tasks_vision_jni.so")
    }
    variant.instrumentation.transformClassesWith(SilentMediaPipe::class.java, com.android.build.api.instrumentation.InstrumentationScope.ALL) {}
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-video:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // Hand effects (HandEffects.kt): drawing into the recorded video, and recognising hand shapes on the phone.
    implementation("androidx.camera:camera-effects:1.4.2")
    // 0.10.29 on purpose: from 1.0 on it brings a second engine Bliss doesn't use, 25 MB more for every processor.
    implementation("com.google.mediapipe:tasks-vision:0.10.29")
    // Trimming and silencing videos before they are sent, exact to the frame (MediaEdit.kt).
    implementation("androidx.media3:media3-transformer:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")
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
