import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val gitShortSha = providers.exec {
    commandLine("git", "rev-parse", "--short=12", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "local" } }.getOrElse("local")

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) {
        keystorePropsFile.inputStream().use(::load)
    }
}

fun releaseSigningValue(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFilePath = releaseSigningValue("storeFile", "VDR_SUITE_KEYSTORE_PATH")
val releaseStorePassword = releaseSigningValue("storePassword", "VDR_SUITE_KEYSTORE_PASSWORD")
val releaseKeyAlias = releaseSigningValue("keyAlias", "VDR_SUITE_KEY_ALIAS")
val releaseKeyPassword = releaseSigningValue("keyPassword", "VDR_SUITE_KEY_PASSWORD")
val hasReleaseSigningConfig = releaseStoreFilePath != null &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "de.vdrsuite.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.vdrsuite.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = 6
        versionName = "1.0.0"

        buildConfigField("String", "BUILD_PHASE", "\"v1.0\"")
        buildConfigField("String", "BUILD_FINGERPRINT", "\"b$gitShortSha\"")
    }

    base.archivesName.set("vdr-suite-android-tv-1.0.0")

    if (hasReleaseSigningConfig) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            // In local LAN dev builds, RFC1918 / .local HTTP is allowed with an explicit UI warning.
            buildConfigField("boolean", "ALLOW_LAN_HTTP", "true")
            resValue("string", "app_name", "VDR-Suite")
        }
        create("prod") {
            dimension = "environment"
            buildConfigField("boolean", "ALLOW_LAN_HTTP", "false")
            resValue("string", "app_name", "VDR-Suite")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:security"))
    implementation(project(":core:network"))
    implementation(project(":core:player"))
    implementation(project(":core:ui"))
    implementation(project(":feature:home"))
    implementation(project(":feature:live"))
    implementation(project(":feature:recordings"))
    implementation(project(":feature:timers"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
