plugins {
    id("com.android.application")
}

android {
    namespace = "com.stefanneithor.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.stefanneithor.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 18
        versionName = "1.9.8"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
