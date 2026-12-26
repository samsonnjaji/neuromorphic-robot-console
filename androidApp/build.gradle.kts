plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(17)
}

android {
    namespace = "com.samsonnjaji.nrc"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.samsonnjaji.nrc"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = rootProject.version.toString()
    }

    // The release key stays with its owner; without it the release build is left unsigned.
    val keystore = providers.environmentVariable("NRC_ANDROID_KEYSTORE").orNull
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = providers.environmentVariable("NRC_ANDROID_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("NRC_ANDROID_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("NRC_ANDROID_KEY_PASSWORD").get()
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("release")
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
}
