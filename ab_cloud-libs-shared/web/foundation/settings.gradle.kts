// #2216 the wasm foundation's own build root: what is left of android-shim (#2463: only what the ai libs and logic-wasm tests need), libs:platform
// and libs:terminal-core, compiled and tested alone in headless Chrome by wasm-platform-compile.yml. The repositories and the version catalog are
// declared here.
pluginManagement {
    includeBuild("../../build-logic")   // #2490 fleet.kmp.lib (libs:platform)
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
include(":libs:platform")
project(":libs:platform").projectDir = file("../../libs/platform")
include(":ai-libs")
include(":dist-probe")
include(":libs:ui-kit")   // #2463 a multiplatform lib: its own build file, both targets
project(":libs:ui-kit").projectDir = file("../../libs/ui-kit")
include(":libs:ui-icons")
project(":libs:ui-icons").projectDir = file("../../libs/ui-icons")
include(":libs:bottomnav")
project(":libs:bottomnav").projectDir = file("../../libs/bottomnav")
include(":libs:theme-background")
project(":libs:theme-background").projectDir = file("../../libs/theme-background")
include(":libs:ui-nav-bars")
project(":libs:ui-nav-bars").projectDir = file("../../libs/ui-nav-bars")
include(":libs:chat")   // #2490 the chat client and C3 Bot feed: its wasm half
project(":libs:chat").projectDir = file("../../libs/chat")
project(":android-shim").projectDir = file("../android-shim")
project(":ai-libs").projectDir = file("../ai-libs")
