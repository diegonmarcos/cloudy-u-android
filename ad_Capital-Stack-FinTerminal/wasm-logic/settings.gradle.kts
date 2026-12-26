// #2354 the gradle root that compiles FinTerminal's commonMain for Kotlin/Wasm and runs checks on it, until the app itself
// is a shared wasm app (the generated web root then compiles it). Repositories as ab_cloud-libs-shared/web/foundation.
pluginManagement {
    repositories {
        google()
        maven { name = "MavenCentralGoogleMirror"; url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        maven { name = "MavenCentralGoogleMirror"; url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        // Kotlin/Wasm toolchain downloads (PREFER_SETTINGS ignores the repositories the Kotlin plugin adds to the project).
        ivy {
            name = "Node.js distributions"
            url = uri("https://nodejs.org/dist")
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        ivy {
            name = "Yarn distributions"
            url = uri("https://github.com/yarnpkg/yarn/releases/download")
            patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.yarnpkg", "yarn") }
        }
        ivy {
            name = "Binaryen distributions"
            url = uri("https://github.com/WebAssembly/binaryen/releases/download")
            patternLayout { artifact("version_[revision]/[module]-version_[revision]-[classifier].[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.github.webassembly", "binaryen") }
        }
    }
    versionCatalogs {
        create("libs") {
            from(files("../../ab_cloud-libs-shared/web/gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "finterm-wasm-logic"
include(":android-shim")
project(":android-shim").projectDir = file("../../ab_cloud-libs-shared/web/android-shim")
