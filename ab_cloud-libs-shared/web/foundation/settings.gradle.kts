// #2216 the wasm foundation's own gradle root: the Android compatibility layer for Kotlin/Wasm (../android-shim, S3) and the seam catalogue
// libs:platform (../platform, S4), compiled and tested alone in headless Chrome by wasm-platform-compile.yml. A root of its own, NOT a project of the
// shared web root (..), so the shell pages that include that root configure exactly what they did before. The repositories and the toolchain
// block are the shared root's; the version catalog is that root's (Kotlin and Compose Multiplatform pinned once).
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
        // Kotlin/Wasm toolchain downloads. Declared HERE because PREFER_SETTINGS ignores the
        // repositories the Kotlin plugin adds to the project, which left Node unresolvable.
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
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "libs-shared-web-foundation"
include(":android-shim")
include(":platform")
include(":ai-libs")
include(":libs:ui-kit")   // #2463 a multiplatform lib: its own build file, both targets
project(":libs:ui-kit").projectDir = file("../../libs/ui-kit")
project(":android-shim").projectDir = file("../android-shim")
project(":platform").projectDir = file("../platform")
project(":ai-libs").projectDir = file("../ai-libs")
