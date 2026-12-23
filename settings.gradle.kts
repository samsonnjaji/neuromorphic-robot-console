pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // The Kotlin web toolchain registers its own project repositories; the ones below replace them.
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        toolDistribution("https://nodejs.org/dist", "v[revision]/[artifact](-v[revision]-[classifier]).[ext]", "org.nodejs")
        toolDistribution("https://github.com/yarnpkg/yarn/releases/download", "v[revision]/[artifact](-v[revision]).[ext]", "com.yarnpkg")
        toolDistribution(
            "https://github.com/WebAssembly/binaryen/releases/download",
            "version_[revision]/[module]-version_[revision]-[classifier].[ext]",
            "com.github.webassembly"
        )
    }
}

fun RepositoryHandler.toolDistribution(url: String, layout: String, group: String) = exclusiveContent {
    forRepository {
        ivy(url) {
            patternLayout { artifact(layout) }
            metadataSources { artifact() }
        }
    }
    filter { includeGroup(group) }
}

rootProject.name = "neuromorphic-robot-console"
include(":nrc-core", ":composeApp", ":androidApp", ":platform-api")
project(":nrc-core").projectDir = file("core/nrc-core")
project(":platform-api").projectDir = file("services/platform-api")
