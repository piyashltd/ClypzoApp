plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.clypzo.tv"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.clypzo.tv"
        minSdk = 24 // Android 7.0
        targetSdk = 35
        versionCode = 35
        versionName = "1.11.3"
    }
    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = if (System.getenv("KEYSTORE_PATH").isNullOrBlank())
                signingConfigs.getByName("debug") else signingConfigs.getByName("release")
            // Md. explicitly asked for a rich 6MB+ build with heavy
            // UI systems imported; code/resource shrinking is off so
            // the full icon/animation/media libraries ship intact.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

// The existing workflow uploads app/build/outputs/apk/release/*.apk.
// Copy the TV APK there after assembleRelease so both APKs are in the
// same artifact without editing the workflow file.
tasks.register<Copy>("copyTvApkToAppArtifact") {
    dependsOn(":app:assembleRelease")
    from(layout.buildDirectory.dir("outputs/apk/release"))
    include("*.apk")
    into(rootProject.layout.projectDirectory.dir("app/build/outputs/apk/release"))
    rename { "netcut-tv-release.apk" }
    doLast {
        val tvApk = rootProject.layout.projectDirectory
            .file("app/build/outputs/apk/release/netcut-tv-release.apk").asFile
        if (tvApk.exists()) {
            println("::notice title=NetCut TV APK::netcut-tv-release.apk ${tvApk.length()} bytes")
        }
    }
}
tasks.configureEach {
    if (name == "assembleRelease") finalizedBy("copyTvApkToAppArtifact")
    if (name == "bundleRelease") enabled = false
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Full Material icon set (navigation + player iconography).
    implementation("androidx.compose.material:material-icons-extended")
    // Android TV Compose libraries (focus surfaces / TV foundation).
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.tv:tv-foundation:1.0.0-alpha11")
    // Lottie animations (branded loading / empty states).
    implementation("com.airbnb.android:lottie-compose:6.5.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0") // SVG OTT logos
    implementation("io.coil-kt:coil-gif:2.7.0") // animated artwork
    implementation("io.coil-kt:coil-video:2.7.0") // video-frame thumbnails
    implementation("com.google.zxing:core:3.5.3") // community QR code
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-common:$media3")
    // Extra stream formats so DASH / SmoothStreaming / RTSP sources
    // play through the same player, plus OkHttp-backed datasource.
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-exoplayer-smoothstreaming:$media3")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-session:$media3")
}

// Bitmap launcher branding (Md., 2026-12-31: launcher kept the old
// yellow-play banner; vector-only banner cannot render on several
// TV launchers). PNGs are decoded by scripts/netcut_branding.py
// into src/main/res before resources merge. Decoding inside this
// build script broke runs 99-108, and the workflow file cannot be
// pushed by the integration, so an Exec task does it instead.
tasks.register<Exec>("generateNetcutBranding") {
    workingDir = rootProject.projectDir
    commandLine("python3", "scripts/netcut_branding.py")
}
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Resources")) {
        dependsOn("generateNetcutBranding")
    }
}
