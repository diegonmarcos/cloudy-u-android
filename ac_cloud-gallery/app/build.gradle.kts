import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileInputStream
// Imported rather than spelled out inline: in a .kts the `java` accessor
// shadows the package root, so a fully-qualified java.time.* reference does
// not resolve.
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kspAndroid)
    alias(libs.plugins.roomPlugin)
    alias(libs.plugins.hiltAndroid)
    alias(libs.plugins.baselineProfilePlugin)
    alias(libs.plugins.kotlin.compose.compiler)
    id("kotlin-parcelize")
    alias(libs.plugins.kotlinSerialization)
    id("apk-versioning")
    id("manifest-config")
}

manifestConfig {
    if (isOffline) {
        stripPermissions.set(
            listOf(
                "android.permission.INTERNET",
                "android.permission.ACCESS_WIFI_STATE",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.CHANGE_WIFI_MULTICAST_STATE",
                "android.permission.ACCESS_FINE_LOCATION"
            )
        )
    }
}

// Wall-clock versionCode, the fleet convention every other constellation app
// already uses: minutes since 2026-01-01 UTC over a 3,000,000 base, so each
// build is strictly newer than the one before it. This replaces a versionCode
// hardcoded to 51101 (the upstream ReFra version), which never moved between
// builds — so the Constellation updater never saw an upgrade and left whatever
// APK was already installed in place. CI passes COMMS_BUILD_TIMESTAMP so the
// code matches the release tag; otherwise the build time is used.
val wallClockVersionCode: Int = run {
    val base = LocalDateTime.of(2026, 1, 1, 0, 0)
    var built = LocalDateTime.now(ZoneOffset.UTC)
    System.getenv("COMMS_BUILD_TIMESTAMP")?.let { stamp ->
        runCatching {
            built = LocalDateTime.parse(
                stamp,
                DateTimeFormatter.ofPattern("yyyyMMdd.HHmmss")
            )
        }
    }
    val minutes = Duration.between(base, built).toMinutes()
    if (minutes > 0) (3000000L + minutes).toInt() else 3000000
}

val abiVersionCodes = mapOf(
    "arm64-v8a" to 4,
    "armeabi-v7a" to 3,
    "x86_64" to 2,
    "x86" to 1,
    "universal" to 0
)

// #826 the build commit, baked into versionName "(sha-xxxxxxxx)" + BuildConfig.GIT_SHORT_SHA so
// Store Details (libs/appstore BuiltFrom) and About can name the installed build. Same
// derivation as the rest of the fleet: GITHUB_SHA first, `git rev-parse` locally, 8 hex.
// versionCode is untouched. File names keep the bare version (`galleryVersion`): the
// APK name must not grow a space and parentheses for build.sh's globs.
val gitShortSha: String = (System.getenv("GITHUB_SHA")?.takeIf { it.isNotBlank() }
    ?: providers.exec {
        commandLine("git", "rev-parse", "--short=8", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim())
    .take(8)

val galleryVersion = "5.1.1"

@Suppress("UNCHECKED_CAST")
val buildJson = groovy.json.JsonSlurper().parse(file("../build.json")) as Map<String, Any?>

apkVersioning {
    // #2049 no per-ABI digit and no x10: each ABI is its own asset, and the fleet rule IS the code (offset 0, multiplier 1)
    flavorVersionCodes.set(abiVersionCodes.mapValues { 0 })
    versionCodeMultiplier.set(1)
    outputFileName.set("{appName}-{fileVersion}-{versionCode}{suffix}-{ml}-{abi}-{buildType}")
    variables.put("appName", "Cloud-Gallery")
    variables.put("fileVersion", galleryVersion)
    val offlineSuffix = if (isOffline) "-offline" else ""
    variables.put("suffix", offlineSuffix)
}

val copySegmentModelsTask = tasks.register<Copy>("copySegmentModels") {
    from(file("../ml-models/segment")) {
        include("mobile_sam_image_encoder.onnx")
        include("sam_mask_decoder_single.onnx")
    }
    into(layout.buildDirectory.dir("generated/assets/ml-models"))
}

tasks.configureEach {
    val mergesAssets = name.contains("merge", ignoreCase = true) &&
        name.contains("Assets", ignoreCase = true)
    // The WithML flavor registers the generated ml-models dir as an asset source
    // set. Lint model/report tasks read that directory too, so they must also
    // depend on copySegmentModels to avoid Gradle implicit-dependency failures.
    val readsMlAssets = name.contains("WithML", ignoreCase = true) &&
        name.contains("Lint", ignoreCase = true)
    if (mergesAssets || readsMlAssets) {
        dependsOn(copySegmentModelsTask)
        // Reassemble any split large models (e.g. arcface.onnx) into the ml-models
        // asset dir before the APK asset merge reads it.
        dependsOn(":ml-models:assembleModels")
    }
    // Guard: fail the build if an unmanaged asset exceeds GitHub's 100 MB limit.
    if (name.startsWith("assemble") || name.startsWith("bundle")) {
        dependsOn(":ml-models:checkModelSizes")
    }
}

// #2049 THE fleet version rule (1_cicd/src/gradle/fleet-version.gradle, the same rule the managed apps carry): versionCode =
// base + the source commit's minute since 2026-01-01, versionName = "<build.json android.version_name MAJOR.MINOR>.<minute>".
// Checked on the built APK by 1_cicd/src/scripts/cloud-android-version-guard.py before every publish.
apply(from = generateSequence(projectDir) { it.parentFile }.map { File(it, "1_cicd/src/gradle/fleet-version.gradle") }.first { it.isFile })
val fleetVersionCode: Int = extra["fleetVersionCode"] as Int
val fleetVersionName: String = extra["fleetVersionName"] as String
android {
    androidResources {
        // FLEET RULE (#299): English is the fleet's base language. Unlisted locales are dropped
        // from resources.arsc, so a Spanish phone resolves the English strings in values/.
        localeFilters += listOf("en")
    }

    namespace = "com.diegonmarcos.mediacenter"
    compileSdk = 37

    // Native HEIC tiled decoder (libheif + libde265, built via CMake/NDK). Pinned to the latest
    // stable NDK r29 line and CMake 3.31.x. CMake 4.x is intentionally avoided because it drops
    // support for `cmake_minimum_required(VERSION < 3.5)`, which breaks libde265/libheif scripts.
    ndkVersion = "29.0.14033849"

    defaultConfig {
        // Launcher label = build.json::name, the application's one name (#351).
        resValue("string", "app_name", buildJson["display_name"].toString())
        applicationId = "com.diegonmarcos.mediacenter"
        minSdk = 29
        targetSdk = 37
        // #2049 was wallClockVersionCode x10 + ABI / galleryVersion: the fleet rule (build.json::android.version_code_base
        // 40000000 keeps it above the 34.8M codes published before; galleryVersion still names the files)
        versionCode = fleetVersionCode
        versionName = "$fleetVersionName (sha-$gitShortSha)"
        buildConfigField("String", "GIT_SHORT_SHA", "\"$gitShortSha\"")
        // Cloud Drive's one shared store (its build.json::storage.shared_root): vault sync writes there.
        @Suppress("UNCHECKED_CAST")
        val driveSharedRoot = ((groovy.json.JsonSlurper().parse(file("../../ac_cloud-drive/build.json")) as Map<String, Any?>)
            ["storage"] as Map<String, Any?>)["shared_root"].toString()
        buildConfigField("String", "DRIVE_SHARED_ROOT", "\"$driveSharedRoot\"")
        // build.json::ui, the shared nav bars' declaration; shell/GalleryDeclarations.kt is its only reader.
        @Suppress("UNCHECKED_CAST")
        val ui = buildJson["ui"] as Map<String, Any?>
        val uiSectionsB64 = Base64.getEncoder().encodeToString(groovy.json.JsonOutput.toJson(ui["sections"]).toByteArray())
        buildConfigField("String", "UI_SECTIONS_B64", "\"$uiSectionsB64\"")
        buildConfigField("String", "UI_BOTTOM_NAV", "\"${(ui["bottom_nav"] as List<*>).joinToString(",")}\"")
        buildConfigField("String", "UI_DEFAULT_SECTION", "\"${ui["default_section"]}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        val offlinePrefix = if (isOffline) "-offline" else ""
        base.archivesName.set("Cloud-Gallery-$galleryVersion-$versionCode$offlinePrefix")

        externalNativeBuild {
            cmake {
                // Only the tiny JNI is compiled here; libheif/libde265 are linked as prebuilt
                // static libs, so this stays fast.
                cppFlags += "-std=c++17"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    lint.baseline = file("lint-baseline.xml")

    signingConfigs {
        create("release") {
            storeFile = file("release_key.jks")
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appProvider"] = "com.diegonmarcos.mediacenter.debug.media_provider"
            buildConfigField("Boolean", "ALLOW_ALL_FILES_ACCESS", "$allowAllFilesAccess")
            buildConfigField("Boolean", "OFFLINE_MODE", "$isOffline")
            buildConfigField("Boolean", "MAPS_ENABLED", "$includeMaps")
            buildConfigField("Boolean", "IMMICH_ENABLED", "$includeImmich")
            buildConfigField("Boolean", "OWNCLOUD_ENABLED", "$includeOwncloud")
            buildConfigField("Boolean", "NEXTCLOUD_ENABLED", "$includeNextcloud")
            buildConfigField("Boolean", "WEBDAV_ENABLED", "$includeWebdav")
            buildConfigField("Boolean", "SMB_ENABLED", "$includeSmb")
            buildConfigField("Boolean", "NFS_ENABLED", "$includeNfs")
            buildConfigField(
                "String",
                "CONTENT_AUTHORITY",
                "\"com.diegonmarcos.mediacenter.debug.media_provider\""
            )
            buildConfigField("Boolean", "ENABLE_INDEXING", "false")
            buildConfigField("Boolean", "ALLOW_INSECURE_TLS", "true")
        }
        getByName("release") {
            manifestPlaceholders += mapOf(
                "appProvider" to "com.diegonmarcos.mediacenter.media_provider"
            )
            isMinifyEnabled = true
            isShrinkResources = true
            setProguardFiles(
                listOf(
                    getDefaultProguardFile("proguard-android-optimize.txt"),
                    "proguard-rules.pro"
                )
            )
            signingConfig = signingConfigs.getByName("release")
            buildConfigField("Boolean", "ALLOW_ALL_FILES_ACCESS", "$allowAllFilesAccess")
            buildConfigField("Boolean", "OFFLINE_MODE", "$isOffline")
            buildConfigField("Boolean", "MAPS_ENABLED", "$includeMaps")
            buildConfigField("Boolean", "IMMICH_ENABLED", "$includeImmich")
            buildConfigField("Boolean", "OWNCLOUD_ENABLED", "$includeOwncloud")
            buildConfigField("Boolean", "NEXTCLOUD_ENABLED", "$includeNextcloud")
            buildConfigField("Boolean", "WEBDAV_ENABLED", "$includeWebdav")
            buildConfigField("Boolean", "SMB_ENABLED", "$includeSmb")
            buildConfigField("Boolean", "NFS_ENABLED", "$includeNfs")
            buildConfigField("String", "CONTENT_AUTHORITY", "\"com.diegonmarcos.mediacenter.media_provider\"")
            buildConfigField("Boolean", "ENABLE_INDEXING", "true")
            buildConfigField("Boolean", "ALLOW_INSECURE_TLS", "true")
        }
        create("staging") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            isMinifyEnabled = false
            isShrinkResources = false
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            manifestPlaceholders["appProvider"] = "com.diegonmarcos.mediacenter.staging.debug.media_provider"
            buildConfigField(
                "String",
                "CONTENT_AUTHORITY",
                "\"com.diegonmarcos.mediacenter.staging.debug.media_provider\""
            )
            buildConfigField("Boolean", "ALLOW_ALL_FILES_ACCESS", "$allowAllFilesAccess")
            buildConfigField("Boolean", "ENABLE_INDEXING", "true")
            buildConfigField("Boolean", "OFFLINE_MODE", "$isOffline")
            buildConfigField("Boolean", "MAPS_ENABLED", "$includeMaps")
            buildConfigField("Boolean", "IMMICH_ENABLED", "$includeImmich")
            buildConfigField("Boolean", "OWNCLOUD_ENABLED", "$includeOwncloud")
            buildConfigField("Boolean", "NEXTCLOUD_ENABLED", "$includeNextcloud")
            buildConfigField("Boolean", "WEBDAV_ENABLED", "$includeWebdav")
            buildConfigField("Boolean", "SMB_ENABLED", "$includeSmb")
            buildConfigField("Boolean", "NFS_ENABLED", "$includeNfs")
            buildConfigField("Boolean", "ALLOW_INSECURE_TLS", "true")
        }
        create("gplay") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".gplay"
            ndk.debugSymbolLevel = "FULL"
            manifestPlaceholders["appProvider"] = "com.diegonmarcos.mediacenter.gplay.media_provider"
            buildConfigField("Boolean", "ALLOW_ALL_FILES_ACCESS", "false")
            buildConfigField("Boolean", "OFFLINE_MODE", "$isOffline")
            buildConfigField("Boolean", "MAPS_ENABLED", "$includeMaps")
            buildConfigField("Boolean", "IMMICH_ENABLED", "$includeImmich")
            buildConfigField("Boolean", "OWNCLOUD_ENABLED", "$includeOwncloud")
            buildConfigField("Boolean", "NEXTCLOUD_ENABLED", "$includeNextcloud")
            buildConfigField("Boolean", "WEBDAV_ENABLED", "$includeWebdav")
            buildConfigField("Boolean", "SMB_ENABLED", "$includeSmb")
            buildConfigField("Boolean", "NFS_ENABLED", "$includeNfs")
            buildConfigField("String", "CONTENT_AUTHORITY", "\"com.diegonmarcos.mediacenter.gplay.media_provider\"")
            buildConfigField("Boolean", "ENABLE_INDEXING", "true")
            buildConfigField("Boolean", "ALLOW_INSECURE_TLS", "false")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    assetPacks += listOf(":ml-models")

    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
    }

    // #2356 wasm-pure Kotlin lives in src/commonMain (no web build compiles Gallery's yet); the form the purity guard reads (W4).
    sourceSets.getByName("main").kotlin.srcDir("src/commonMain/kotlin")

    sourceSets {
        getByName("main") {
            // Conditional maps/offline source set
            if (!isOffline) {
                kotlin.srcDir("src/maps/kotlin")
            } else {
                kotlin.srcDir("src/offline/kotlin")
            }
            // Conditional cloud networking source set
            if (!isOffline) {
                kotlin.srcDir("src/cloud/kotlin")
            } else {
                kotlin.srcDir("src/nocloud/kotlin")
            }
            // Conditional cloud provider source sets
            if (includeImmich) {
                kotlin.srcDir("src/immich/kotlin")
            } else {
                kotlin.srcDir("src/noimmich/kotlin")
            }
            if (includeOwncloud) {
                kotlin.srcDir("src/owncloud/kotlin")
            } else {
                kotlin.srcDir("src/noowncloud/kotlin")
            }
            if (includeNextcloud) {
                kotlin.srcDir("src/nextcloud/kotlin")
            } else {
                kotlin.srcDir("src/nonextcloud/kotlin")
            }
            // Shared WebDAV base + capability framework, compiled when any
            // WebDAV-family provider (ownCloud / Nextcloud / generic) is enabled.
            if (includeOwncloud || includeNextcloud || includeWebdav) {
                kotlin.srcDir("src/webdav/kotlin")
            }
            if (includeWebdav) {
                kotlin.srcDir("src/genericwebdav/kotlin")
            } else {
                kotlin.srcDir("src/nogenericwebdav/kotlin")
            }
            // Shared network-filesystem base (loopback bridge + scanner + thumbnailer),
            // compiled when any net-fs provider (SMB / NFS) is enabled.
            if (includeSmb || includeNfs) {
                kotlin.srcDir("src/netfs/kotlin")
            }
            if (includeSmb) {
                kotlin.srcDir("src/smb/kotlin")
            } else {
                kotlin.srcDir("src/nosmb/kotlin")
            }
            if (includeNfs) {
                kotlin.srcDir("src/nfs/kotlin")
            } else {
                kotlin.srcDir("src/nonfs/kotlin")
            }
        }
        // For withML APK builds, include ML model assets directly
        // (asset packs are AAB-only, so for APK builds we inline them)
        val isBundleBuild = gradle.startParameter.taskNames.any {
            it.contains("bundle", ignoreCase = true)
        }
        if (!isBundleBuild) {
            maybeCreate("WithML").apply {
                assets.srcDirs(
                    "../ml-models/src/main/assets",
                    "${layout.buildDirectory.get().asFile}/generated/assets/ml-models"
                )
            }
        }
    }

    flavorDimensions += listOf("abi", "ml")
    productFlavors {
        abiVersionCodes.forEach { (abi, _) ->
            create(abi) {
                dimension = "abi"
                if (abi == "universal") {
                    ndk.abiFilters.addAll(listOf("x86", "x86_64", "armeabi-v7a", "arm64-v8a"))
                } else {
                    ndk.abiFilters.add(abi)
                }
            }
        }
        create("WithML") {
            dimension = "ml"
            buildConfigField("Boolean", "ML_MODELS_BUNDLED", "true")
        }
        create("NoML") {
            dimension = "ml"
            buildConfigField("Boolean", "ML_MODELS_BUNDLED", "false")
        }
    }

}

room {
    schemaDirectory("$projectDir/schemas/")
}

composeCompiler {
    includeSourceInformation = true
    stabilityConfigurationFiles = listOf(
        rootProject.layout.projectDirectory.file("stability_config.conf")
    )
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xcontext-parameters")
    }
}

dependencies {
    implementation(project(":libs:analytics"))
    implementation(project(":libs:ml-l-image"))
    // The shared navigation bars (first row, second row, bottom nav, page background) and their icon catalog.
    implementation(project(":libs:bottomnav"))
    implementation(project(":libs:ui-icons"))
    implementation(project(":libs:theme-background"))
    implementation(project(":libs:ui-nav-bars"))
    // #1630 fleet-default Configs tail: Agents, Logcat, X-Ray App register themselves on the shared strip.
    implementation(project(":libs:fleetconfigs-agents"))
    implementation(project(":libs:fleetconfigs-logcat"))
    implementation(project(":libs:fleetconfigs-xray"))
    implementation(project(":libs:fleet-data-client"))   // #1547 the release notes are read at RUNTIME from Cloud Store, never baked into the APK
    implementation(project(":libs:perms"))   // #1515 every grant opens its Configs > Perms row (PermsLink)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.androidx.lifecycle.process)
    runtimeOnly(libs.androidx.profileinstaller)
    implementation(project(":libs:cropper"))
    implementation(project(":libs:panoramaviewer"))
    "baselineProfile"(project(mapOf("path" to ":baselineprofile")))

    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)

    // Core - Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.compose.lifecycle.runtime)

    // Compose
    implementation(libs.compose.activity)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.androidx.startup.runtime)

    // Compose - Shimmer
    implementation(libs.compose.shimmer)
    // Compose - Material3
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.window.size)
    implementation(libs.androidx.adaptive)
    implementation(libs.androidx.adaptive.layout)
    implementation(libs.androidx.adaptive.navigation)

    // Compose - Accompanists
    implementation(libs.accompanist.permissions)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.accompanist.drawablepainter)

    // Android MDC - Material
    implementation(libs.material)

    // Kotlin - Coroutines
    implementation(libs.kotlinx.coroutines.core)
    runtimeOnly(libs.kotlinx.coroutines.android)

    // Kotlin - Immutable Collections
    implementation(libs.kotlinx.collections.immutable)

    implementation(libs.kotlinx.serialization.json)

    // Dagger - Hilt
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.dagger.hilt)
    implementation(libs.androidx.hilt.common)
    implementation(libs.androidx.hilt.work)
    ksp(libs.dagger.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)

    // Room
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    // Kotlin Extensions and Coroutines support for Room
    implementation(libs.room.ktx)

    // SQLCipher for encrypted Room database
    implementation(libs.sqlcipher.android)
    implementation(libs.sqlite.ktx)

    // Coders
    implementation(libs.jxl.coder.coil)
    implementation(libs.avif.coder.coil)
    implementation(libs.jp2forandroid)
    implementation(libs.androidsvg)
    implementation(libs.nga.tiff)

    // Sketch
    implementation(libs.sketch.compose)
    implementation(libs.sketch.view)
    implementation(libs.sketch.animated.gif)
    implementation(libs.sketch.animated.heif)
    implementation(libs.sketch.animated.webp)
    implementation(libs.sketch.extensions.compose)
    implementation(libs.sketch.http.ktor)
    implementation(libs.sketch.svg)
    implementation(libs.sketch.video)

    // Glide
    implementation(libs.glide.compose)
    ksp(libs.glide.ksp)

    // Exo Player
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)

    // Exif Interface
    implementation(libs.androidx.exifinterface)
    implementation(libs.metadata.extractor)

    // NanoHTTPD - Embedded HTTP server for FCast media serving
    implementation(libs.nanohttpd)

    // Datastore Preferences
    implementation(libs.datastore.prefs)

    // Fuzzy Search
    implementation(libs.fuzzywuzzy.kotlin)

    // Aire
    implementation(libs.aire)

    // Subsampling
    implementation(libs.zoomimage.compose.glide)
    implementation(libs.zoomimage.compose.sketch)

    // Splashscreen
    implementation(libs.androidx.core.splashscreen)

    // Jetpack Security
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)

    // Composables - Core
    implementation(libs.core)

    // Worker
    implementation(libs.androidx.work.runtime.ktx)

    // Composable - Scrollbar
    implementation(project(":libs:scrollbar"))

    // Crash telemetry, constellation default. There is nothing to call:
    // libs:core's CoreInitProvider is a manifest-merged ContentProvider, so
    // declaring the dependency IS the integration, and it installs before
    // Application.onCreate — which is exactly where a crash that reads as
    // "the app does not open" happens.
    implementation(project(":libs:core"))

    // ONNX Runtime (CPU + NNAPI)
    implementation(libs.onnxruntime.android)

    // Haze
    implementation(libs.haze)
    implementation(libs.haze.materials)

    // MapLibre Native SDK
    if (includeMaps) {
        implementation(libs.maplibre.native)
    }

    implementation(libs.okhttp)
    if (includeImmich || includeOwncloud || includeNextcloud || includeWebdav) {
        implementation(libs.okhttp.logging)
    }

    // Immich
    if (includeImmich) {
        implementation(libs.retrofit)
        implementation(libs.retrofit.kotlinx.serialization)
        implementation(libs.retrofit.converter.gson)
    }

    // Network filesystem providers (gated)
    if (includeSmb) {
        implementation(libs.smbj)
    }
    if (includeNfs) {
        implementation(libs.nfs.client)
    }

    // Tests
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")   // ChangelogDatasetTest parses the served dataset on the JVM: android.jar's org.json is a stub there
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.mockwebserver)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.tooling)
    debugRuntimeOnly(libs.compose.ui.test.manifest)
}

val isOffline: Boolean
    get() {
        val fl = rootProject.file("app.properties")
        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("OFFLINE", "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }

val includeMaps: Boolean
    get() = !isOffline

val allowAllFilesAccess: Boolean
    get() {
        val fl = rootProject.file("app.properties")

        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("ALL_FILES_ACCESS", "true").toBoolean()
        } catch (_: Exception) {
            true
        }
    }

val includeImmich: Boolean
    get() {
        if (isOffline) return false
        val fl = rootProject.file("app.properties")
        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("INCLUDE_IMMICH", "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }

val includeOwncloud: Boolean
    get() {
        if (isOffline) return false
        val fl = rootProject.file("app.properties")
        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("INCLUDE_OWNCLOUD", "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }

val includeNextcloud: Boolean
    get() {
        if (isOffline) return false
        val fl = rootProject.file("app.properties")
        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("INCLUDE_NEXTCLOUD", "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }

val includeWebdav: Boolean
    get() {
        if (isOffline) return false
        val fl = rootProject.file("app.properties")
        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("INCLUDE_WEBDAV", "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }

val includeSmb: Boolean
    get() {
        if (isOffline) return false
        val fl = rootProject.file("app.properties")
        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("INCLUDE_SMB", "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }

val includeNfs: Boolean
    get() {
        if (isOffline) return false
        val fl = rootProject.file("app.properties")
        return try {
            val properties = Properties()
            properties.load(FileInputStream(fl))
            properties.getProperty("INCLUDE_NFS", "false").toBoolean()
        } catch (_: Exception) {
            false
        }
    }