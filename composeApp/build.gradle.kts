import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    android {
        namespace = "com.samsonnjaji.nrc.shared"
        compileSdk = 37
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        // Packs the bundled font into the Android app.
        androidResources { enable = true }
    }

    jvm()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()
    }
    jvmToolchain(17)

    sourceSets {
        commonMain.dependencies {
            implementation(project(":nrc-core"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.websockets)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        // Plain Java networking that Android and desktop share.
        androidMain { kotlin.srcDir("src/javaMain/kotlin") }
        jvmMain { kotlin.srcDir("src/javaMain/kotlin") }
        androidMain.dependencies {
            implementation(libs.ktor.client.cio)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.ktor.client.cio)
        }
    }
}

compose.resources { packageOfResClass = "com.samsonnjaji.nrc.resources" }

compose.desktop {
    application {
        mainClass = "com.samsonnjaji.nrc.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "NRC"
            packageVersion = rootProject.version.toString()
            description = "Neuromorphic Robotics Console"
            vendor = "Samson Sibona Njaji"
            licenseFile.set(rootProject.file("LICENSE"))
            windows {
                iconFile.set(file("icons/nrc.ico"))
                menuGroup = "NRC"
                shortcut = true
                perUserInstall = true
                // Fixed for the life of the product: Windows uses it to recognise upgrades.
                upgradeUuid = "7B1B0C1E-6C7C-4E0B-9B5B-2F2E0A7D5C41"
            }
            macOS {
                iconFile.set(file("icons/nrc.icns"))
                bundleID = "com.samsonnjaji.nrc"
            }
            linux { iconFile.set(file("icons/nrc.png")) }
        }
    }
}
