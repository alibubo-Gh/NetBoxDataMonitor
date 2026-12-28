plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.netbox.datamonitor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.netbox.datamonitor"
        minSdk = 26
        targetSdk = 32
        versionCode = 1
        versionName = "0.1"
    }
}
