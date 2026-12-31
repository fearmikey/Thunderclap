plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.fearmikey.thunderclap"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.fearmikey.thunderclap"
        minSdk = 29            // photo picker backport + MediaStore IS_PENDING without storage permission
        targetSdk = 37
        versionCode = 4
        versionName = "0.3.1"
    }

    buildTypes {
        release {
            // No signingConfig: the build must produce app-release-unsigned.apk.
            // scripts/build-release.sh signs it; F-Droid compares against the unsigned build.
            isMinifyEnabled = true
            isShrinkResources = true
            // Reproducible builds: don't embed the git commit hash (META-INF/version-control-info.textproto).
            vcsInfo {
                include = false
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }

    // F-Droid: don't embed the Google-signed dependency metadata blob in the APK/AAB.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Reproducible builds: AGP's compiled ART baseline profile is not byte-stable across machines.
tasks.whenTaskAdded {
    if (name.contains("ArtProfile")) enabled = false
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)

    // Video analysis: preview player, audio decode, overlay export (Apache-2.0, Google Maven)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.ui.compose)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    debugImplementation(libs.androidx.ui.tooling)
}
