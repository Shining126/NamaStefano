import java.util.Properties

plugins {
    id("com.android.application")
}

// Caricamento configurazione firma Release da file locale gitignored (keystore.properties)
// oppure da variabili d'ambiente (usate automaticamente in GitHub Actions).
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
if (keystorePropsFile.exists()) {
    keystorePropsFile.inputStream().use { keystoreProps.load(it) }
}

fun signingValue(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

val releaseStorePath = signingValue("storeFile", "KEYSTORE_FILE")
val releaseStorePass = signingValue("storePassword", "KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "KEY_ALIAS")
val releaseKeyPass = signingValue("keyPassword", "KEY_PASSWORD")
val hasReleaseSigning = !releaseStorePath.isNullOrBlank()
        && !releaseStorePass.isNullOrBlank()
        && !releaseKeyAlias.isNullOrBlank()
        && !releaseKeyPass.isNullOrBlank()

// Fail-fast: se viene richiesta una build Release senza chiave di firma, blocca subito la compilazione
// invece di generare silenziosamente un APK non firmato o firmato in debug.
val wantsReleaseBuild = gradle.startParameter.taskNames.any {
    it.contains("Release", ignoreCase = true)
}
if (wantsReleaseBuild && !hasReleaseSigning) {
    throw GradleException(
        "Firma Release mancante: configura keystore.properties oppure le variabili KEYSTORE_FILE, " +
            "KEYSTORE_PASSWORD, KEY_ALIAS e KEY_PASSWORD prima di compilare una build Release."
    )
}

android {
    namespace = "com.namastefano.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.namastefano.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 26
        versionName = "2.1.0"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStorePath!!)
                storePassword = releaseStorePass
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPass
            }
        }
    }

    buildTypes {
        getByName("release") {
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // Zero dipendenze runtime nell'APK (solo Android SDK + Java 17).
    // Dipendenze esclusive per i test automatici JVM (non entrano mai nell'APK):
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
