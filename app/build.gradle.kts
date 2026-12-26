plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ciVersionCode = providers.gradleProperty("ciVersionCode").orNull?.toIntOrNull() ?: 1

android {
    namespace = "com.pelico.screenofftimer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pelico.screenofftimer"
        minSdk = 24
        targetSdk = 34
        versionCode = ciVersionCode
        versionName = "1.$ciVersionCode"
    }

    signingConfigs {
        create("appKey") {
            storeFile = rootProject.file("signing/release.jks")
            storePassword = "android"
            keyAlias = "screenoff"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("appKey")
        }
        release {
            signingConfig = signingConfigs.getByName("appKey")
            isMinifyEnabled = false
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
}

dependencies {
    // KTV 原生播放用 ExoPlayer（与 onelist 同版本，老 TV 兼容性已验证）；HLS 由 exoplayer-hls 模块提供
    implementation("com.google.android.exoplayer:exoplayer-core:2.18.7")
    implementation("com.google.android.exoplayer:exoplayer-ui:2.18.7")
    implementation("com.google.android.exoplayer:exoplayer-hls:2.18.7")
    // OkHttp：调 /api、/ws 与 ExoPlayer 数据源共用
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 带 BASIC 鉴权与 HTTP/1.1 的数据源（HLS 清单/分片走它）
    implementation("com.google.android.exoplayer:extension-okhttp:2.18.7") {
        exclude(group = "com.squareup.okhttp3")
    }
}
