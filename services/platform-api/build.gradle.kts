plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    application
}

group = "com.samsonnjaji.nrc"
version = rootProject.version

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.samsonnjaji.nrc.api.MainKt")
}

// The server distribution carries the web client, so one process serves both.
distributions.main {
    contents {
        from(project(":composeApp").layout.buildDirectory.dir("dist/wasmJs/productionExecutable")) { into("web") }
        from(rootProject.file("LICENSE"))
    }
}
listOf("installDist", "distZip", "distTar").forEach { name ->
    tasks.named(name) { dependsOn(":composeApp:wasmJsBrowserDistribution") }
}

dependencies {
    implementation(project(":nrc-core"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.body.limit)
    implementation(libs.ktor.server.call.id)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hikari)
    implementation(libs.postgresql)
    implementation(libs.flyway.core)
    implementation(libs.flyway.database.postgresql)
    implementation(libs.aws.s3)
    implementation(libs.aws.auth)
    implementation(libs.aws.apache.client)

    runtimeOnly(libs.logback)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.websockets)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.junit)
}
