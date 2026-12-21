plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.andrej.glasstv"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.andrej.glasstv"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
        // Standalone TV launcher by default (no phone remote server / Bonjour advertising).
        // Pass -PenableRemote=true when building for a TV paired with the Glass iPhone app.
        val enableRemote = providers.gradleProperty("enableRemote").map(String::toBoolean).getOrElse(false)
        buildConfigField("boolean", "ENABLE_REMOTE", enableRemote.toString())
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal sideload build: signed with the local debug key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources { noCompress += listOf("jpg") }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.media3.exoplayer)
    implementation(libs.profileinstaller)
}
