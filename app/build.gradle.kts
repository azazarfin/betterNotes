import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun loadProps(path: String): Properties = Properties().apply {
    val f = rootProject.file(path)
    if (f.exists()) f.inputStream().use(::load)
}

val versionProps = loadProps("version.properties")
val localProps = loadProps("local.properties")
val keystoreProps = loadProps("keystore.properties")

fun resolveConfig(
    envName: String,
    gradleProp: String? = null,
    props: Properties? = null,
    propKey: String? = null
): String? {
    return System.getenv(envName)?.trim()?.takeIf { it.isNotEmpty() }
        ?: gradleProp?.let { (project.findProperty(it) as? String)?.trim()?.takeIf { v -> v.isNotEmpty() } }
        ?: propKey?.let { props?.getProperty(it)?.trim()?.takeIf { v -> v.isNotEmpty() } }
}

val appVersionName: String = resolveConfig("VERSION_NAME", "versionName", versionProps, "VERSION_NAME") ?: "1.0.0"
val appVersionCode: Int = resolveConfig("VERSION_CODE", "versionCode", versionProps, "VERSION_CODE")?.toIntOrNull()
    ?: error("Invalid VERSION_CODE; must be a positive integer")

val defaultSyncUrl: String = resolveConfig(
    envName = "BETTERNOTES_SYNC_URL",
    gradleProp = "betternotes.syncUrl",
    props = localProps,
    propKey = "betternotes.syncUrl"
).orEmpty().trimEnd('/')

val releaseStorePath = resolveConfig("ANDROID_KEYSTORE_PATH", "android.keystorePath", keystoreProps, "storeFile")
val releaseStorePassword = resolveConfig("ANDROID_KEYSTORE_PASSWORD", "android.keystorePassword", keystoreProps, "storePassword")
val releaseKeyAlias = resolveConfig("ANDROID_KEY_ALIAS", "android.keyAlias", keystoreProps, "keyAlias")
val releaseKeyPassword = resolveConfig("ANDROID_KEY_PASSWORD", "android.keyPassword", keystoreProps, "keyPassword")

val releaseKeystoreFile = releaseStorePath?.let { path ->
    val f = file(path)
    if (f.isAbsolute) f else rootProject.file(path)
}
val hasReleaseSigning = releaseKeystoreFile != null &&
    releaseKeystoreFile.exists() &&
    !releaseStorePassword.isNullOrEmpty() &&
    !releaseKeyAlias.isNullOrEmpty() &&
    !releaseKeyPassword.isNullOrEmpty()

android {
    namespace = "com.betternotes.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.betternotes.app"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        val escapedSyncUrl = defaultSyncUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "DEFAULT_SYNC_URL", "\"$escapedSyncUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // Lets debug builds install side-by-side with the signed production release app
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            // Strip ~8.2 MB of unused BouncyCastle post-quantum lookup tables pulled in transitively by pdfbox-android
            excludes += "org/bouncycastle/pqc/**"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.pdfbox.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
