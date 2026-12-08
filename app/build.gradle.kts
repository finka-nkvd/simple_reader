plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseKey = providers.environmentVariable("READER_KEYSTORE").orNull
val releaseStorePassword = providers.environmentVariable("READER_STORE_PASSWORD").orNull
val releaseAlias = providers.environmentVariable("READER_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("READER_KEY_PASSWORD").orNull
val releaseCredentials = listOf(releaseKey, releaseStorePassword, releaseAlias, releaseKeyPassword)
require(releaseCredentials.all { it.isNullOrBlank() } || releaseCredentials.none { it.isNullOrBlank() }) {
    "Set all four READER_* signing variables, or leave all unset for an unsigned release."
}

android {
    namespace = "com.simple.reader"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.simple.reader"
        minSdk = 21
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["readerAppLabel"] = "@string/app_name"
    }
    signingConfigs {
        if (!releaseKey.isNullOrBlank()) {
            create("distribution") {
                storeFile = file(releaseKey)
                storePassword = releaseStorePassword
                keyAlias = releaseAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        debug {
            if (providers.gradleProperty("readerTestInstall").orNull == "true") {
                applicationIdSuffix = ".test"
                manifestPlaceholders["readerAppLabel"] = "@string/app_name_test"
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("distribution")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = true }
}

dependencies {
    implementation("androidx.activity:activity:1.9.3")
}
