import com.android.build.api.variant.impl.VariantOutputImpl
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.backbar.crystal"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.backbar.crystal"
        minSdk = 36
        targetSdk = 37
        versionCode = 161
        versionName = "2.9.0-pin.72.17"
        // Disable the Home notification service and both hosts together.
        // A restored preference must not reactivate the unfinished slide.
        val homeSlideAvailable = false
        buildConfigField("boolean", "HOME_SLIDE_AVAILABLE", homeSlideAvailable.toString())
        manifestPlaceholders["homeSlideAvailable"] = homeSlideAvailable
    }

    val keystorePropertiesFile = rootProject.file("keystore.properties")
    var releaseSigning = signingConfigs.getByName("debug")

    try {
        val keystoreProperties = Properties()
        FileInputStream(keystorePropertiesFile).use { inputStream ->
            keystoreProperties.load(inputStream)
        }

        releaseSigning = signingConfigs.create("release") {
            keyAlias = keystoreProperties.getProperty("keyAlias")
            keyPassword = keystoreProperties.getProperty("keyPassword")
            storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
            storePassword = keystoreProperties.getProperty("storePassword")
        }
    } catch (_: Exception) {
    }

    buildTypes {
        debug {
            signingConfig = releaseSigning
        }
        release {
            optimization {
                enable = true
            }
            signingConfig = releaseSigning
        }
        // Keep Xposed entry points and runtime reflection names intact. CI
        // uses its temporary test certificate when no release key is present.
        create("beta") {
            isDebuggable = false
            optimization { enable = false }
            signingConfig = releaseSigning
            matchingFallbacks += listOf("release")
        }
        create("dev") {
            initWith(getByName("release"))
            optimization {
                enable = true
            }
            signingConfig = releaseSigning
            matchingFallbacks += listOf("release")
        }
        create("review") {
            initWith(getByName("release"))
            optimization {
                enable = true
            }
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    androidResources {
        // Keep the historical renders out of every installable variant.
        ignoreAssetsPatterns.addAll(listOf("eclipse.mp4", "LiquidBar-Eclipse.mp4"))
        // LiquidBar uses its own vector icons. No screen requests SFCompose catalog symbols.
        ignoreAssetsPatterns.add("*.sfc")
        noCompress.add("m4a")
    }
    lint {
        checkReleaseBuilds = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output is VariantOutputImpl) {
                output.outputFileName = "LiquidBar ${android.defaultConfig.versionName}.apk"
            }
        }
    }
}

tasks.register("printVersionName") {
    val versionName = android.defaultConfig.versionName
    doLast {
        println(versionName)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)
    implementation("io.github.neoruaa.glasmio:glasmio-ui:0.1.7")
    implementation(libs.kyant.shapes)
    implementation(libs.libxposed.service)
    compileOnly(libs.libxposed.api)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation("junit:junit:4.13.2")
}
