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
// yellow-play banner). Banner/icon were vector XML only; several
// TV launchers cannot render a vector banner and fall back to a
// cached old bitmap. Real PNGs (320x180 xhdpi banner, all
// densities) are decoded at build time because binary files
// cannot go through the text-only repository push.
val netcutBrandingRes = layout.buildDirectory.dir("generated/netcut-branding/res")
android {
    sourceSets {
        getByName("main") {
            res.srcDir(netcutBrandingRes)
        }
    }
}
val generateNetcutBranding = tasks.register("generateNetcutBranding") {
    outputs.dir(netcutBrandingRes)
    doLast {
        try {
            val files = mapOf(
            "drawable-mdpi/tv_banner_netcut.png" to "iVBORw0KGgoAAAANSUhEUgAAAKAAAABaCAIAAACwpMoFAAAEOklEQVR42u3aT0gjVxwH8N9MZpPWdEtNNLV4MCxCgli6BzVSetOLNLbrpRdzEYIXL+pBlCBEEKyiFg+eJCAqBUtZIk2D0D9ePKzowZ6MoHiwa0ATdV3ZJGNmXg+vDSLuRraThJl8P6eXyfiC8/X7MjMOEQAAAAAAAAAAAAAAAAAAAAAAAGhF+J8///LDqne8+5OSyY0H5NdFmAfuEAs6+3cmS278g/kxDrfRAgbjB4wSo8Gg84BRYjQYdB4wSmz8BiNjLNGg84BRYjQYdB4wSowGg84D1rzEi4uLjDHG2NbWVm5jMBjkGxsbG+/sdls2myWiRCLB3s7tdvMZOjo6wuHwycmJLMtXV1eHh4eRSMRisdyevKmpie8sSRLfsrOz8/CPMEiDC7RQt7S0dHV15d2tublZ+I8kSURUVVXFX3Z2dvJ9Jicnc/vEYjFBEBYWFqLRaFtb2/DwsM1mc7lcfX19iqLwGfLK+xEFOtSSwVak8fHxtbU1VVW1nXZwcNDv9xNRf3//0tISEV1fX8fj8fX1dSzRxStxMplsaGjw+XwaHyNRHBoa4vMvLy/jO7hkJiYmiGhsbMxsNms4rcvlcjgcRBSLxWRZRsDvU2JNhEKhg4MDp9PZ29v7jt22t7dzZzeRSCTvtDabjQ/Ozs5wFl3KjLPZ7OjoKBEFAoGKioqHnGR5vd68056fn/NBdXU1Ai6x1dXV3d3dmpqanp4erebc398/PT0lIrfb/bbFP7d053bgl09ElMlkyjpgbUvMGAsEAvyyRKs5VVWdmpoiIrvd3t3dfe8+e3t7fFBXV3dnkHsLDdZGNBrd3NzUds7Z2dlQKEREc3NzPp/ParU6HI729vZwOGy1WvmNjuPjYyIaGBhwOp12uz0YDPKrqZmZmXIPWPOzrZGRkQeeZDHG6uvrH7Iw+P1+r9e7sbExPT19eXl5dHQUCoXMZjO/F3ZxceHxeObn5ysrK2OxWDweb21tXVlZ8Xg8pW1wYR981woefMcSDaUI+HbzAA0GHQaMEqPBoPOAUWLjNxgZl4ru/+Ef+8D+WLjnav4vNfuFKM1m38zcvOFbnorSr5ZPskRP08kLxtBgjdWmEoWY1p1O1qYST1JJ/rIzc1mbStSmEj8qaSJ6duseGR//qcjlk66RT7J+UTI3RE8E0+eixH/Pb0wWIvq5zL4sihpwgUp8r1eM/aHIueJ+KT76VBBfM/a7IiNgg2T8XMkQ0bcmi0D0TLLwWmeIIWCD+E2Rrxj7TBC/Eh99LVpykSNgg5RYJhZRMkT0vfmjjwXhJVNfqDcI2FB4ZZ2CiY8ZEQI2VIlfqDd/s38fgn+eTeNGh15liN37R8OIPOlzKmMlW6KLeTqNgJExAgYEjBIjYCi/gFFiNBh0fh1cm0q89wP0xXnyXr8Lm6D3A4GAsUQDAAAAAAAAAAAAAAAAAAAA6Ms/EVIEuU5Oe1UAAAAASUVORK5CYII=",
            "drawable-hdpi/tv_banner_netcut.png" to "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",
            "drawable-xhdpi/tv_banner_netcut.png" to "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",
            "drawable-xxhdpi/tv_banner_netcut.png" to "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",
            "drawable-xxxhdpi/tv_banner_netcut.png" to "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uUslCGA4zj3wwAPR9iK+++67CwsLlSgJhw8fDl5QUFCgSghgNMH9Wk1NzRtvvNHloby8vIB71KlVXV0dTtz5559/bFZ17969wQtOPvlk33sIYOjvKisrW1tbuzw0Z86cU045RYkSFfMjFk444YTTTz+9F66k999s9va2AEYTTLx27dq1bNmyLg9lZ2cHbNlBNDt27Ii5pnc+eyrar1Y/SGjeLCcnJ+aalpYW3wACGIjXo48+euTIkS4P3XjjjWeddZYSJaS6ujrmmksvvbQXriTay/qD3Nzc+M8Wz+KYXxEBjCaYf/jqq6+ef/75Lg+lp6c/8sgjSpSQzZs3t7e3B6+ZNm3aoEGDevpKYu74kdA1xLO4oaHBN4AARgaTgAULFhw8eLDrIv/613aHTkh9ff37778fvCYnJ+emm27q6SuJ+TjY4MGD48/gmPdCWltb9+3b5xtAAAMJaGho+N3vftflIR9QmISVK1fGXDN37tzi4uIevYza2tqYa0pLS+M8W8yVu3bt8hCWAEYTTMKeeeaZuro6dUiJ5cuXx9xvMj8//+WXX+7R32/27NlTX18fvOaKK66I82yTJ08OXnDMfkAkAhiOad99993jjz+uDqkq5h//+MeYy375y18uW7Ys6Tv8eXl5CxcuDJ6H/uCDD4JPMn369JibV4dCobFjx5599tnBazZt2uSlF8BogknGCy+8EHOGlTg99dRT8dxRuPHGG6uqqhLdeTsrK6uioqK2tvaOO+5IT08PWPn2228Hn+qUU06JueNKRkbGwoULY17VO++843UXwEAyWlpaHn74YXVIicbGxnvuuSeelVdddVVtbe3NN98cTytcUlLy0EMP7d69e9GiRUVFRTHXV1VVNTc3B6+prKy8++6709K6/u80Pz+/qqpq7NixwSfZvHnz559/7nUXwGiCSdLy5cs//fTTXv6iY8aM6UzWkiVLjtlirlixYsWKFfGsLCoqevHFF/fs2bNs2bIpU6acd955Q4YMycjIKCgoOOOMM8rLy2fOnPniiy/u2LHj888/f/jhh4cMGRLnNTQ0NLz++usxl/3+97//6KOPKioqzjnnnIKCgoyMjKKionHjxj3yyCM7d+688sorY55h0aJFfnz6m3Ql4IcMXtXerA7d1NHRMW/evNWrVytFStxyyy0jRowoLy+PZ/GQIUNmzZo1a9as1F7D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",
            "mipmap-mdpi/ic_launcher_netcut.png" to "iVBORw0KGgoAAAANSUhEUgAAADAAAAAwCAIAAADYYG7QAAAApUlEQVR42u2WOwqAMBBE1wiKhZ2d9/IensR7eC87OwtRECxsJJW4s7As88qQYvImPxFCCCG+KT7OW5ouG5mvQ0TGc1NOzki/lzKUtYhMVYs1lLxVpgpkIUlrCJ4pVmUWkjCGgJkiVoaVhDQEyRS3srckX4aUmQJV9vwofO0hi0zhTlm/r+4MYTMFvRiBkmCGUJlCv2UQSWBD+kzRvx8WVyUhhBBf3BBZJzjn0r/1AAAAAElFTkSuQmCC",
            "mipmap-hdpi/ic_launcher_netcut.png" to "iVBORw0KGgoAAAANSUhEUgAAAEgAAABICAIAAADajyQQAAAA40lEQVR42u2YPQrCYBAF1wiKhZ2d98o9PIn3yL3s0lmIgmARSKUghH2P/TLTBgPjvPxoBAAAAAAAADjYLPnw7XD6dWh4PyPi8rovPMM/J/lKl/SF9dt9RFx3R1exrtUpJop5o+UWM7oxxWrRdMXEbgqxKVqbxfSDVN88ZG46MfEgpcWUg/Q8xwRuarF5kNluhmKai835SpUazSMmiMZLcLVoWWLzPxYuN6aYE61qsfNjXN3No7yYKxrFqkUTFdO7McVq0aTFlG5MsVo0ilWL5ikmcGOK1aJRrK2foQAAAAAAAHY+R2QzUv3ypLMAAAAASUVORK5CYII=",
            "mipmap-xhdpi/ic_launcher_netcut.png" to "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAIAAABt+uBvAAABOklEQVR42u2ZMQqCABhGzaBoaHPrXt2jk3SP7tXW1hAGQYMQTkWg/e+L9yaHcHi9z0ybRkREREREREREREREECymPd150338zOnRDweH+3WmM3978je0v/9O9sv1cHBcbfkFtY6IKCgoorKCUhw5MbCgiIgoBWEdFQt6RWRBqUNjXaSBjhCCyEOjFIQdGvE+COUIJIg5NOidNCcilqBxRBBHuIJoQ0P/WSVERBSEGhq0IM7QAp4H1UbEFQQZGrogwtB85BouqDyiAkHj958WNIGj2ogyrkGFjsoEpQzNXzGwoN3toqB4R04MLwgeEaIgsiMnFiIIGxGoIKYjJxYlCBiRBaUJokVELAjlyIllCuJExC0I4siJJQsiRGRB4YLKIwooqNaRE/sLQRHvP0REREREREREREREZFaeR/9CbB9G/hQAAAAASUVORK5CYII=",
            "mipmap-xxhdpi/ic_launcher_netcut.png" to "iVBORw0KGgoAAAANSUhEUgAAAJAAAACQCAIAAABoJHXvAAABTUlEQVR42u3bMQrCUBBF0W8EJYWdnftyH67EfbivdHYWoiDYhlQRJGFmzulSiML1jZWtAQAAAAAAAAAAAAAAABDRZq03Hvrjry+5fV7jx8v7keZjzNcF+nKdt/vx43V3KLiwriGYkQmmmZMomJEJppmTKJiRCUbSYAVHFn5h1Zo5iYIZmWCaOYmCGZlgmjmJghmZYJo5iYIZmWCUDpZ1ZJkXlrKZkyiYkQmmmZMomJEJppmT6CQamWCaCeYkrmHyb/C/jEywAM0Ei/1LJpjDKBihg1UeWdSFlW3mJAq2lNPzLphmgiFY5ZFZmGBGJphmTqJgRiaYZk6iYEYmmGZOomBGJhilg2UdWeaFpWzmJApmZIJp5iQKZmSCUTdYmpEVWliOZk6iYEYmmGZOomBGJhiChR9Z3YUFbeYkCmZkAAAAAAAAAAAAAAAAAAv4AlhUYKJ9jThqAAAAAElFTkSuQmCC",
            "mipmap-xxxhdpi/ic_launcher_netcut.png" to "iVBORw0KGgoAAAANSUhEUgAAAMAAAADACAIAAADdvvtQAAABq0lEQVR42u3dMQrCMBiG4VhB6eDWzXv1Hj2J9/Be3dwcpILQA6RTUjD0f56xg4Ty+mVsSgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAxHJq/HxzP1T+wvO35A+n77vlM//l2GW6w/9FxvM1f/i43IyHgBCQERKQhgQEAjJCAkJARkhAGkJACMgICUhDAgIBGSEBaUhACMgIISANCQgBGSEBISCvwAgJSEMCQkBGSEBoSEAIyAgJSEMCAgEZIQEhICMkIA1pSEAIyAgJSEMCAgEZIQFpSEAIyAgJCARkhASkIQEhIIyQgDQkoHqbX25DQE00tDlCAkJDAnKRCcgICSjKCIVtKNYCucgE5CITkBESkIaMkCtMQwIqdf+8tC4gDQkIARkhAWkIASEgIyQgBGSEEJCGBISAjJCANISAEJAREpCGBAQCMkICQkBGSEAaEpBXgICMkIA0JCAEhBESkIYEhICMkIBAQEZIQBoSEALCCAlIQwJCQEZIQGhIQAjICAlIQwJCQBghASEgIyQgDQkIBGSEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABgbysSjH7YuTtOhQAAAABJRU5ErkJggg==",
            )
            val base = netcutBrandingRes.get().asFile
            files.forEach { (path, data) ->
                val out = java.io.File(base, path)
                out.parentFile.mkdirs()
                out.writeBytes(java.util.Base64.getDecoder().decode(data))
            }
            println("::notice title=NetCut TV branding::bitmap banner+icon PNGs written for all densities")
        } catch (e: Throwable) {
            println("::error title=NetCut branding failed::" + e.toString())
            throw e
        }
    }
}
tasks.configureEach {
    if (name == "preBuild" || (name.startsWith("merge") && name.endsWith("Resources"))) {
        dependsOn(generateNetcutBranding)
    }
}
