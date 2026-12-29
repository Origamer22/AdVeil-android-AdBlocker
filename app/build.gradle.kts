import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.adveil.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.adveil.app"
        minSdk = 21
        targetSdk = 31
        versionCode = 2
        versionName = "1.0.1-compat"
    }

    buildFeatures {
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "1536m"
            }
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
        }
        create("release") {
            storeFile = rootProject.file("keystore/adveil-release.jks")
            storePassword = System.getenv("ADVEIL_STORE_PASS") ?: "adveil2026release"
            keyAlias = System.getenv("ADVEIL_KEY_ALIAS") ?: "adveil_release"
            keyPassword = System.getenv("ADVEIL_KEY_PASS") ?: "adveil2026release"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.0.20")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}

val copyReleaseApk by tasks.registering {
    val releaseApkDir = layout.buildDirectory.dir("outputs/apk/release")
    mustRunAfter(tasks.matching { it.name == "packageRelease" || it.name == "assembleRelease" })
    doLast {
        val sourceApk = releaseApkDir.get().file("app-release.apk").asFile
        val targetApk = releaseApkDir.get().file("AdVeil-release.apk").asFile
        if (!sourceApk.exists()) {
            throw GradleException("Expected signed release APK at ${sourceApk.absolutePath}")
        }
        sourceApk.copyTo(targetApk, overwrite = true)
    }
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    finalizedBy(copyReleaseApk)
}
