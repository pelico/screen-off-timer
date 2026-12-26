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
        minSdk = 19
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
