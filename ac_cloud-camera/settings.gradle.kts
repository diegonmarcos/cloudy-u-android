pluginManagement {
    // #2490 fleet.kmp.lib, for :shared: the web build, and -Pfleet.shared=true until the APK build's checksums cover it
    if (providers.gradleProperty("fleet.wasm").orNull == "true" || providers.gradleProperty("fleet.shared").orNull == "true") includeBuild("../ab_cloud-libs-shared/build-logic")
    repositories {
        google()
        maven { name = "MavenCentralGoogleMirror"; url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
}
dependencyResolutionManagement {
    val web = providers.gradleProperty("fleet.wasm").orNull == "true"
    repositoriesMode.set(if (web) RepositoriesMode.PREFER_SETTINGS else RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { name = "MavenCentralGoogleMirror"; url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        if (web) {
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
    }
}
rootProject.name = "Camera"
include(":app")
if (providers.gradleProperty("fleet.wasm").orNull == "true" || providers.gradleProperty("fleet.shared").orNull == "true") {
    include(":shared")
    // :shared's seams (libs:platform, whose Android side names web-core)
    include(":libs:platform")
    project(":libs:platform").projectDir = file("../ab_cloud-libs-shared/libs/platform")
    include(":libs:web-core")
    project(":libs:web-core").projectDir = file("../ab_cloud-libs-shared/libs/web-core")
}

// Task #461 — the ONE shared image-scan engine (ZXing barcode decode + ML Kit
// OCR + typed-payload parsing), shared BY REFERENCE from ab_cloud-libs-shared.
// Cloud-drive and cloud-gallery compile in the SAME directory; this app
// now does too — one engine, no private copy to drift (#170/#261). projectDir
// is mandatory: the default would resolve to ./libs/ml-l-image, which
// does not exist in this app. Same AGP-9 consumption path gallery uses.
include(":libs:ml-l-image")
project(":libs:ml-l-image").projectDir = file("../ab_cloud-libs-shared/libs/ml-l-image")
// #798 sound identification's contract, by reference the same way (the engine is a Store lib).
include(":libs:ml-l-sound")
project(":libs:ml-l-sound").projectDir = file("../ab_cloud-libs-shared/libs/ml-l-sound")

// Fleet mesh membership: libs:core manifest-merges the CONSTELLATION_DATA
// signature permission and, through libs:devtools, FleetTokenProvider +
// FleetMemberReceiver + the MESH_MEMBER <queries> intent — without them the
// SuperApp and every sibling cannot see or reach this app. devtools is not
// optional: core declares `api project(':libs:devtools')`, which resolves
// against THIS settings file. Same pair, same reason as gallery.
include(":libs:core")
project(":libs:core").projectDir = file("../ab_cloud-libs-shared/libs/core")
include(":libs:devtools")
project(":libs:devtools").projectDir = file("../ab_cloud-libs-shared/libs/devtools")
// #873 libs:core declares `api project(':libs:fleetconfig-model')` (the setup contract): the include is not optional.
include(":libs:fleetconfig-model")
project(":libs:fleetconfig-model").projectDir = file("../ab_cloud-libs-shared/libs/fleetconfig-model")
// #1122 libs:core declares `api project(':libs:crash')` (the default crash handler and screen): the include is not optional.
include(":libs:crash")
project(":libs:crash").projectDir = file("../ab_cloud-libs-shared/libs/crash")
// #1533 the shared on-device vision toolkit (detection, frame mapping, analyzer lifecycle), by reference.
include(":libs:ml-l-vision-mlkit")
project(":libs:ml-l-vision-mlkit").projectDir = file("../ab_cloud-libs-shared/libs/ml-l-vision-mlkit")
// #868 the fleet's bottom island + page-tab strips + NavDecl: ui/ModeNav.kt is the mode switcher.
include(":libs:bottomnav")
project(":libs:bottomnav").projectDir = file("../ab_cloud-libs-shared/libs/bottomnav")
// #2140 libs:bottomnav `api`s the Account client (the shared Profile page) and that `api`s the contracts: the includes are not optional.
include(":libs:fleet-endpoints")
project(":libs:fleet-endpoints").projectDir = file("../ab_cloud-libs-shared/libs/fleet-endpoints")
include(":libs:fleet-endpoints-android")
project(":libs:fleet-endpoints-android").projectDir = file("../ab_cloud-libs-shared/libs/fleet-endpoints-android")
// #1160 the nav icon catalog libs:bottomnav draws every glyph from.
include(":libs:ui-icons")
project(":libs:ui-icons").projectDir = file("../ab_cloud-libs-shared/libs/ui-icons")
// #1352 Configs ▸ General / ▸ About (libs:ui-nav-bars, opened from More settings); its `api` deps theme-background and perms.
include(":libs:ui-nav-bars")
project(":libs:ui-nav-bars").projectDir = file("../ab_cloud-libs-shared/libs/ui-nav-bars")
include(":libs:fleetconfigs-agents")
project(":libs:fleetconfigs-agents").projectDir = file("../ab_cloud-libs-shared/libs/fleetconfigs-agents")
include(":libs:fleetconfigs-logcat")
project(":libs:fleetconfigs-logcat").projectDir = file("../ab_cloud-libs-shared/libs/fleetconfigs-logcat")
include(":libs:fleetconfigs-xray")
project(":libs:fleetconfigs-xray").projectDir = file("../ab_cloud-libs-shared/libs/fleetconfigs-xray")
include(":libs:perms")
project(":libs:perms").projectDir = file("../ab_cloud-libs-shared/libs/perms")
include(":libs:location-client")
project(":libs:location-client").projectDir = file("../ab_cloud-libs-shared/libs/location-client")
include(":libs:fleet-data-client")
project(":libs:fleet-data-client").projectDir = file("../ab_cloud-libs-shared/libs/fleet-data-client")
include(":libs:theme-background")
project(":libs:theme-background").projectDir = file("../ab_cloud-libs-shared/libs/theme-background")
// #1908 libs:scanner: the shared document-scanner toolkit (engines + Compose screens), and the two libs it reuses and the kit it draws with.
include(":libs:scanner")
project(":libs:scanner").projectDir = file("../ab_cloud-libs-shared/libs/scanner")
include(":libs:pdf")
project(":libs:pdf").projectDir = file("../ab_cloud-libs-shared/libs/pdf")
include(":libs:ml-l-image-ocr")
project(":libs:ml-l-image-ocr").projectDir = file("../ab_cloud-libs-shared/libs/ml-l-image-ocr")
include(":libs:ui-kit")
project(":libs:ui-kit").projectDir = file("../ab_cloud-libs-shared/libs/ui-kit")
// Gradle 9 fails outright on a project directory that does not exist, and the
// implicit ':libs' container resolves to <root>/libs which this app does not
// have. Point it at the shared root, exactly as gallery does; the leaf
// above already names its own projectDir, so this only gives the container
// something real to point at.
project(":libs").projectDir = file("../ab_cloud-libs-shared/libs")
