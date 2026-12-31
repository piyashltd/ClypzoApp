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

// Bitmap launcher branding (Md., 2026-12-31: TV launcher kept the
// old yellow-play banner). The banner/icon shipped as vector XML
// only; several TV launchers cannot render a vector banner and
// fall back to their cached old bitmap. Android TV banners must
// be bitmaps (320x180 at xhdpi), so generate real PNGs for every
// density at build time -- binary files cannot go through the
// text-only repository push, the build creates them instead.
val netcutBrandingRes = layout.buildDirectory.dir("generated/netcut-branding/res")
android.sourceSets.getByName("main").res.srcDir(netcutBrandingRes)
val generateNetcutBranding = tasks.register("generateNetcutBranding") {
    outputs.dir(netcutBrandingRes)
    doLast {
        System.setProperty("java.awt.headless", "true")
        try {
        fun drawN(g: java.awt.Graphics2D, pts: List<Pair<Double, Double>>, color: java.awt.Color) {
            val poly = java.awt.Polygon()
            pts.forEach { poly.addPoint(it.first.toInt(), it.second.toInt()) }
            g.color = color
            g.fillPolygon(poly)
        }
        fun canvas(w: Int, h: Int): Pair<java.awt.image.BufferedImage, java.awt.Graphics2D> {
            val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(
                java.awt.RenderingHints.KEY_ANTIALIASING,
                java.awt.RenderingHints.VALUE_ANTIALIAS_ON,
            )
            g.setRenderingHint(
                java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            )
            g.color = java.awt.Color.BLACK
            g.fillRect(0, 0, w, h)
            return img to g
        }
        // Design 1 Classic Red N, in the vector's 320x180 space.
        fun banner(w: Int, h: Int): java.awt.image.BufferedImage {
            val (img, g) = canvas(w, h)
            val s = w / 320.0
            fun pts(vararg p: Pair<Int, Int>) = p.map { it.first * s to it.second * s }
            drawN(g, pts(50 to 140, 50 to 40, 68 to 40, 98 to 92, 98 to 40, 116 to 40, 116 to 140, 98 to 140, 68 to 88, 68 to 140), java.awt.Color(0x8F, 0x06, 0x0D))
            drawN(g, pts(42 to 140, 42 to 40, 60 to 40, 90 to 92, 90 to 40, 108 to 40, 108 to 140, 90 to 140, 60 to 88, 60 to 140), java.awt.Color(0xE5, 0x09, 0x14))
            fun text(str: String, x: Double, y: Double, size: Double, color: java.awt.Color, maxW: Double) {
                var px = size * s
                g.font = java.awt.Font("SansSerif", java.awt.Font.BOLD, px.toInt().coerceAtLeast(6))
                val width = g.fontMetrics.stringWidth(str)
                if (width > maxW * s) {
                    px *= (maxW * s) / width
                    g.font = java.awt.Font("SansSerif", java.awt.Font.BOLD, px.toInt().coerceAtLeast(6))
                }
                g.color = color
                g.drawString(str, (x * s).toFloat(), (y * s).toFloat())
            }
            text("NETCUT", 128.0, 92.0, 30.0, java.awt.Color.WHITE, 142.0)
            text("TV", 128.0, 126.0, 25.0, java.awt.Color(0xE5, 0x09, 0x14), 60.0)
            g.color = java.awt.Color(0xE5, 0x09, 0x14)
            g.fillRect((128 * s).toInt(), (140 * s).toInt(), (142 * s).toInt(), maxOf(1, (4 * s).toInt()))
            g.dispose()
            return img
        }
        fun icon(size: Int): java.awt.image.BufferedImage {
            val (img, g) = canvas(size, size)
            val s = size / 108.0
            fun pts(vararg p: Pair<Int, Int>) = p.map { it.first * s to it.second * s }
            drawN(g, pts(34 to 84, 34 to 24, 46 to 24, 68 to 58, 68 to 24, 80 to 24, 80 to 84, 68 to 84, 46 to 50, 46 to 84), java.awt.Color(0x8F, 0x06, 0x0D))
            drawN(g, pts(30 to 84, 30 to 24, 42 to 24, 64 to 58, 64 to 24, 76 to 24, 76 to 84, 64 to 84, 42 to 50, 42 to 84), java.awt.Color(0xE5, 0x09, 0x14))
            g.dispose()
            return img
        }
        val base = netcutBrandingRes.get().asFile
        val densities = listOf(
            "mdpi" to (160 to 90), "hdpi" to (240 to 135),
            "xhdpi" to (320 to 180), "xxhdpi" to (480 to 270),
            "xxxhdpi" to (640 to 360),
        )
        densities.forEach { (density, size) ->
            val dir = java.io.File(base, "drawable-$density").apply { mkdirs() }
            javax.imageio.ImageIO.write(banner(size.first, size.second), "png", java.io.File(dir, "tv_banner.png"))
        }
        listOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)
            .forEach { (density, size) ->
                val dir = java.io.File(base, "mipmap-$density").apply { mkdirs() }
                javax.imageio.ImageIO.write(icon(size), "png", java.io.File(dir, "ic_launcher.png"))
            }
        println("::notice title=NetCut TV branding::bitmap banner+icon PNGs generated for all densities")
        } catch (e: Throwable) {
            println("::error title=NetCut branding generation failed::" + e.toString())
            throw e
        }
    }
}
tasks.configureEach {
    if (name == "preBuild" || (name.startsWith("merge") && name.endsWith("Resources"))) {
        dependsOn(generateNetcutBranding)
    }
}
