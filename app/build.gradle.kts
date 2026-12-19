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

android {
    namespace = "com.namastefano.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.namastefano.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 23
        versionName = "2.0.3"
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
            isMinifyEnabled = false
            isShrinkResources = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
