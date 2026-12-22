plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.sealbook.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.sealbook.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "3.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
        }
        // Release code and resources, signed with the debug key, so an optimised
        // build installs over a debug one on a test device.
        create("staging") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    testOptions {
        unitTests.all {
            // The uniffi bindings load through JNA, which searches this path. The
            // checked-in jniLibs are Android .so files, so a JVM test needs the host
            // build scripts/build-native.sh leaves behind. A test that reaches the
            // native library fails with UnsatisfiedLinkError without it.
            it.systemProperty("jna.library.path", hostNativeLibDir)
            // The shared fixtures live outside this project; without them as an
            // input an edited fixture leaves the test task up to date.
            it.inputs.dir(rootProject.file("../sealbook/crates/sealbook-protocol/fixtures"))
                .optional()
        }
    }
}

/**
 * Where the host build of libsealbook_android lives, for JVM unit tests.
 *
 * Overridable with -PsealbookNativeDir= for a checkout that is not beside this
 * one, or a release profile.
 */
val hostNativeLibDir: String =
    (findProperty("sealbookNativeDir") as String?)
        ?: rootProject.file("../sealbook/target/debug").absolutePath

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.runtime:runtime")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20261213")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    // Only to check that what released builds stored with it still opens.
    androidTestImplementation(libs.androidx.security.crypto)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // ViewModel
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Icons
    implementation(libs.androidx.compose.material.icons.extended)

    // Networking. No HTTP client here: requests go through rustls in the native
    // library, because a Sealbook server requires a key exchange the platform's
    // TLS stack does not offer. See SealbookHttp.
    implementation(libs.moshi.kotlin)
    ksp(libs.moshi.codegen)

    // Encrypted storage for device secrets
    implementation(libs.tink.android)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // UniFFI JNA with 16 KB page-size-compatible native binaries.
    implementation("net.java.dev.jna:jna:5.19.1@aar")
    // The @aar above ships only Android .so files, so a JVM unit test that
    // reaches the uniffi bindings has no jnidispatch to load. The plain jar
    // carries the desktop ones.
    testImplementation("net.java.dev.jna:jna:5.19.1")

    // 16KB page aligned graphics-path
    implementation("androidx.graphics:graphics-path:1.1.0")

    // Fingerprint unlock. BiometricPrompt needs a FragmentActivity host, and its
    // pre-API-28 dialog is built from AppCompat, which is why both are here.
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.fragment.ktx)

    // Bundled QR scanner; works without Google Play services on GrapheneOS.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    // Draws the pairing code as a QR and decodes one the camera sees. Pure Java,
    // so it needs no Play services either.
    implementation(libs.zxing.core)

    // Android Lint and the Moshi code generator run in their own classpaths,
    // which the constraints in the root build file do not reach.
    constraints {
        androidLintTool(libs.bouncycastle.bcpkix)
        androidLintTool(libs.bouncycastle.bcprov)
        androidLintTool(libs.bouncycastle.bcutil)
        androidLintTool(libs.commons.lang3)
        androidLintTool(libs.guava)
        androidLintTool(libs.httpclient)
        ksp(libs.guava)
    }
}