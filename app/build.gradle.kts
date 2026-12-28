plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Set only by the release workflow; absent everywhere else.
val releaseKeystore: File? = System.getenv("RELEASE_KEYSTORE_PATH")?.let { file(it) }?.takeIf { it.isFile }

android {
    namespace = "com.victorious.browser"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.victorious.browser"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
        multiDexEnabled = true
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // Release signing is provided by CI secrets (.github/workflows/release.yml) — do not commit a
        // release keystore. Without RELEASE_KEYSTORE_PATH the release build stays unsigned; it never
        // falls back to the debug key.
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric swaps JVM security providers (e.g. PKCS12) inside its sandbox; give
                // each test class a fresh JVM so plain JUnit tests are not affected by it.
                it.forkEvery = 1
            }
        }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Netty / BouncyCastle ship metadata that collides when merged.
            excludes += "/META-INF/io.netty.versions.properties"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/*.SF"
            excludes += "/META-INF/*.DSA"
            excludes += "/META-INF/*.RSA"
            excludes += "/META-INF/native-image/**"
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            pickFirsts += "/META-INF/MANIFEST.MF"
            pickFirsts += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            // BouncyCastle 1.87 ships the same LICENSE.md in bcprov, bcpkix and bcutil; keep one copy.
            pickFirsts += "META-INF/LICENSE.md"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.swiperefreshlayout)

    // Built-in QR scanner: CameraX (Apache-2.0) + ZXing Core (Apache-2.0, zero Play Services)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)

    // Network inspection layer (localhost proxy + local MITM certs)
    implementation(libs.littleproxy)
    implementation(libs.bouncycastle.bcpkix)
    implementation(libs.bouncycastle.bcprov)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    // WireGuard VPN client (GoBackend/VpnService) — see NOTICE
    implementation(libs.wireguard.tunnel)

    // Deep Research hub: offline phone parsing (Apache-2.0) + EXIF reading (Apache-2.0) — see NOTICE
    implementation(libs.libphonenumber)
    implementation(libs.libphonenumber.carrier)
    implementation(libs.libphonenumber.geocoder)
    implementation(libs.androidx.exifinterface)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    // com.wireguard.config.* (Config/Interface/Peer/Key) has no Android or native-code
    // dependency, so it's usable directly in a plain JUnit test — see WireGuardConfigBuilderTest.
    testImplementation(libs.wireguard.tunnel)
    // Robolectric (test-only, MIT) for Context-dependent bridge/proxy classes — ROADMAP B6
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
