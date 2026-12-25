import java.io.File
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// Cloud C3, web edition: the app's shell (the fleet island and tab strips from build.json::ui)
// over a working Standard keypad, drawn with the shared ui-kit and compiled to Kotlin/Wasm.
// `./gradlew wasmJsBrowserDistribution` writes build/dist/wasmJs/productionExecutable (what
// ship-cloud-c3-wasm zips and releases).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// build.json::ui (bottom_nav, sections, default_section) is what the Android shell bakes into
// BuildConfig; the island and the tab strips here read the same three fields, copied (never forked)
// into the compose resources at build time.
val navResources = layout.buildDirectory.dir("generated/c3-res")
val navJson = layout.buildDirectory.file("generated/c3-nav/c3-nav.json")
val genNav by tasks.registering {
    val source = rootProject.file("../build.json")
    // #2358 the app's own palette (values/colors.xml), so the page and the APK draw the chrome in the same colours
    val colors = rootProject.file("../app/src/main/res/values/colors.xml")
    inputs.file(source)
    inputs.file(colors)
    outputs.file(navJson)
    doLast {
        val ui = (JsonSlurper().parse(source) as Map<*, *>)["ui"] as Map<*, *>
        val out = linkedMapOf(
            "sections" to ui["sections"],
            "bottom_nav" to ui["bottom_nav"],
            "default_section" to ui["default_section"],
            "c3_ops" to ui["c3_ops"],
            "colors" to Regex("""<color name="(c3_\w+)">#([0-9A-Fa-f]{8})</color>""").findAll(colors.readText()).associate { it.groupValues[1] to it.groupValues[2] },
        )
        navJson.get().asFile.apply { parentFile.mkdirs() }.writeText(JsonOutput.toJson(out))
    }
}
// #2207 every document the shared pages read by name (C3Doc), built the way app/build.gradle bakes them into BuildConfig: the ui.* parts of build.json as
// JsonOutput text, the data/*.json files as they are, the two composites (orch_flow + ci_taxonomy, container_projects + container_lifecycle).
// One bundle (c3-docs.json: C3Doc name -> text) that the wasm PlatformDataSource preloads before the first frame.
val docsJson = layout.buildDirectory.file("generated/c3-docs/c3-docs.json")
val genDocs by tasks.registering {
    val build = rootProject.file("../build.json")
    val data = rootProject.file("../data")
    inputs.file(build)
    inputs.dir(data)
    outputs.file(docsJson)
    doLast {
        val slurp = JsonSlurper()
        val ui = (slurp.parse(build) as Map<*, *>)["ui"] as Map<*, *>
        fun text(name: String) = File(data, name).also { check(it.exists()) { "missing data/$name" } }.readText()
        fun obj(name: String) = slurp.parse(File(data, name))
        fun plus(a: Any?, b: Map<String, Any?>): Any? = LinkedHashMap<String, Any?>((a as Map<String, Any?>) + b)
        val c3Ops = ui["c3_ops"] as Map<*, *>?
        val docs = linkedMapOf<String, String>(
            "UI_SECTIONS" to JsonOutput.toJson(ui["sections"] ?: emptyList<Any>()),
            "UI_BOTTOM_NAV" to ((ui["bottom_nav"] ?: emptyList<Any>()) as List<*>).joinToString(","),
            "UI_DEFAULT_SECTION" to (ui["default_section"] ?: "").toString(),
            "UI_ICON_DEFAULT" to (ui["icon_default"] ?: "stack").toString(),
            "UI_EXTERNAL_APPS" to JsonOutput.toJson(ui["external_apps"] ?: emptyList<Any>()),
            "UI_ALIASES" to JsonOutput.toJson(ui["aliases"] ?: emptyMap<String, Any>()),
            "UI_HOME" to JsonOutput.toJson(ui["home"] ?: emptyMap<String, Any>()),
            "UI_TOP_BAR" to JsonOutput.toJson(ui["top_bar"] ?: emptyMap<String, Any>()),
            "UI_APPS_PAGE" to JsonOutput.toJson(ui["apps_page"] ?: emptyMap<String, Any>()),
            "UI_TOPOLOGY" to JsonOutput.toJson(ui["topology"] ?: emptyMap<String, Any>()),
            "UI_PRIVATE_SOURCES" to JsonOutput.toJson(ui["private_sources"] ?: emptyMap<String, Any>()),
            "C3_OPS_BASE_URL" to ((c3Ops?.get("base_url") ?: "").toString()),
            "C3_OPS_MESH_URLS" to (((c3Ops?.get("mesh_urls") ?: emptyList<Any>()) as List<*>).joinToString(",")),
            "INFRA_SLICE" to text("infra_slice.json"),
            "ROUTES" to text("routes.json"),
            "DECLARATIONS" to text("declarations.json"),
            "CONTAINERS_DECLARED" to text("containers_declared.json"),
            "FLEET_SLICE" to text("fleet_slice.json"),
            "PUBLIC_IDENTITIES" to text("public_identities.json"),
            "API_PROVIDERS" to text("api_providers.json"),
            "OPS_MAPS" to text("ops_maps.json"),
            "ALERT_CHANNELS" to text("alert_channels.json"),
            "TESTS_DECLARED" to text("tests_declared.json"),
            "ORCH_FLOW" to JsonOutput.toJson(plus(obj("orch_flow.json"), mapOf("ci_taxonomy" to obj("ci_taxonomy.json")))),
            "MAIL_STACK" to text("mail_stack.json"),
            "MESH_JSON" to text("mesh.json"),
            "VPN_FRAMEWORK" to text("vpn_framework.json"),
            "ROUTING_DECL" to text("routing_decl.json"),
            "NET_DECL" to text("net_decl.json"),
            "MESH_PEERS" to text("mesh_peers.json"),
            "CONTAINER_PROJECTS" to JsonOutput.toJson(plus(obj("container_projects.json"), mapOf("lifecycle" to obj("container_lifecycle.json")))),
            "REPOS_DECLARED" to text("repos_declared.json"),
            "SERVICES_PUBLIC" to text("services_public.json"),
            "SERVICES_PRIVATE" to text("services_private.json"),
        )
        docsJson.get().asFile.apply { parentFile.mkdirs() }.writeText(JsonOutput.toJson(docs))
    }
}
val copyNav by tasks.registering(Copy::class) {
    from(genNav)
    from(genDocs)
    into(navResources.map { it.dir("files") })
}

// #2216 step 6: the Android app's wasm-pure Kotlin is its src/commonMain/kotlin (the directory rule; the purity guard holds it), compiled here as it is.

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("cloud-c3")
        browser {
            // No wasm browser tests: the page is asserted by test/test-c3-web.sh against the
            // dist (Karma's npm fork comes from a GitHub tarball a locked-down network refuses).
            testTask { enabled = false }
            commonWebpackConfig {
                outputFileName = "cloud-c3.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        // the shared Android files see the wasm PlatformDataSource (same package), so they join the wasm source set itself
        wasmJsMain { kotlin.srcDir("../app/src/commonMain/kotlin") }
        commonMain.dependencies {
            implementation("com.diegonmarcos.fleet:fleet-ui")
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.resources)
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

compose.resources {
    packageOfResClass = "com.diegonmarcos.cloudc3.web.generated"
    customDirectory(
        sourceSetName = "wasmJsMain",
        directoryProvider = copyNav.map { navResources.get() },
    )
}
