import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from an untracked signing.local.properties at the repo root (CI writes it from
// secrets). Without it, assembleRelease produces an unsigned APK.
val localSigning = Properties().apply {
    val file = rootDir.resolve("signing.local.properties")
    if (file.isFile) file.inputStream().use(::load)
}
val signingFields = listOf("STORE_FILE", "STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
val signingConfigured = signingFields.all { !localSigning.getProperty(it).isNullOrBlank() }
require(localSigning.isEmpty || signingConfigured) { "Incomplete release signing configuration" }

android {
    namespace = "co.camilo.readerldx"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "co.camilo.readerldx"
        minSdk = 28
        targetSdk = 37
        versionCode = 12
        versionName = "1.0.0-beta.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingConfigured) create("permanentRelease") {
            storeFile = rootDir.resolve(localSigning.getProperty("STORE_FILE"))
            storePassword = localSigning.getProperty("STORE_PASSWORD")
            keyAlias = localSigning.getProperty("KEY_ALIAS")
            keyPassword = localSigning.getProperty("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            if (signingConfigured) signingConfig = signingConfigs.getByName("permanentRelease")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
        // The release build signed with the debug key, installable beside the others: for trying and
        // profiling the app as it really runs (debug builds run Compose several times slower).
        create("preview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".preview"
            matchingFallbacks += "release"
            isProfileable = true
        }
    }

    // Who delivers updates: the GitHub build updates itself from the releases page; the store build (F-Droid,
    // Google Play) has neither that code nor the permission to install packages.
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            isDefault = true
        }
        create("store") { dimension = "distribution" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    // Lists the translations in res/values-* so Android 13 and later offer them in the app's language setting.
    androidResources {
        generateLocaleConfig = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.maxHeapSize = "1g" }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    // Applies the libraries' baseline profiles on sideloaded installs too, so Compose starts precompiled.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("dev.chrisbanes.haze:haze:1.6.10")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.carrot2:morfologik-stemming:2.2.0")
    implementation("org.tukaani:xz:1.10")

    // Parsing only (container, OPF, TOC, resources). Pages are laid out natively; no WebView navigator.
    val readium = "3.4.0"
    implementation("org.readium.kotlin-toolkit:readium-shared:$readium")
    implementation("org.readium.kotlin-toolkit:readium-streamer:$readium")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // Real Android text layout, drawing and FileProvider on the JVM, for the quote card tests.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core-ktx:1.7.0")

    // The glass effect test (docs/performance): counts live glass effects on every screen.
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // The real org.json for OPDS 2 parser tests (android.jar only has stubs on the unit-test classpath).
    testImplementation("org.json:json:20250517")
}
