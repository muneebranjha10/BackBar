plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.muneebranjha10.orbitunlock"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "io.github.muneebranjha10.orbitunlock"
        minSdk = 33
        targetSdk = 37
        versionCode = 4
        testInstrumentationRunner = "io.github.muneebranjha10.orbitunlock.Capture"
        versionName = "1.0.0-test.4"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildTypes {
        create("preview") {
            isDebuggable = false
            optimization { enable = false }
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    testImplementation("junit:junit:4.13.2")
}
