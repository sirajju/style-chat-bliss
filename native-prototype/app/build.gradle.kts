plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val syncBlissBenchmarkAssets by tasks.registering(Sync::class) {
    from("../../src/assets/emoji") {
        include("*.webp")
        into("emoji")
    }
    from("../../src/lib/emoji") {
        include("atlas.json", "modern-atlas.json")
        into("emoji")
    }
    from("../../public/emoji-licenses") {
        into("emoji-licenses")
    }
    from("../../shared/assets/benchmark-media") {
        include("*.png")
        into("media")
    }
    from("../../shared/protocol") {
        include("benchmark-dataset-v1.json")
    }
    into(layout.buildDirectory.dir("generated/blissAssets"))
}

android {
    namespace = "app.bliss.prototype"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.bliss.messenger.prototype"
        minSdk = 23
        targetSdk = 35
        versionCode = 2
        versionName = "0.2-n0-media-emoji"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // CI publishes unsigned release; sign locally with a stable benchmark-only key.
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    sourceSets {
        getByName("main") {
            java.srcDirs("src/main/java", "../../shared/generated")
            assets.srcDir(layout.buildDirectory.dir("generated/blissAssets"))
        }
    }
}

tasks.named("preBuild") {
    dependsOn(syncBlissBenchmarkAssets)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
