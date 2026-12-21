// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    dependencies {
        // The Android Gradle plugin depends on versions of these with known
        // vulnerabilities. Drop an entry once the plugin asks for a patched one.
        constraints {
            classpath(libs.bouncycastle.bcpkix)
            classpath(libs.bouncycastle.bcprov)
            classpath(libs.bouncycastle.bcutil)
            classpath(libs.commons.lang3)
            classpath(libs.guava)
            classpath(libs.httpclient)
            classpath(libs.jdom2)
            classpath(libs.jose4j)
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}