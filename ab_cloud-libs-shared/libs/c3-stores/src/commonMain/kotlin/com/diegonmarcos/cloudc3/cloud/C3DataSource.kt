package com.diegonmarcos.cloudc3.cloud

/**
 * #2203 stage B: the documents the pages draw, asked for by name. The screens and models never read BuildConfig or android.util.Base64; they ask [C3Data].
 * #2503 this is the ONE provider interface of libs:c3-stores: the host app supplies the documents. An Android app names its [C3DataSource] class in
 * META-INF/services/com.diegonmarcos.cloudc3.cloud.C3DataSource (PlatformDataSourceAndroid.kt finds it); Cloud C3's wasm page declares
 * platformDataSource() in its own src/wasmJsMain (build.json::web.docs).
 */
/** [text] of every document is the DECODED text (the build-time documents of app/build.gradle, or what the wasm page reads from its declared route). */
enum class C3Doc {
    CONTAINERS_DECLARED,
    UI_SECTIONS,
    UI_BOTTOM_NAV,
    UI_DEFAULT_SECTION,
    UI_ICON_DEFAULT,
    UI_EXTERNAL_APPS,
    UI_ALIASES,
    UI_HOME,
    ROUTES,
    DECLARATIONS,
    UI_APPS_PAGE,
    UI_TOPOLOGY,
    INFRA_SLICE,
    C3_OPS_BASE_URL,
    FLEET_SLICE,
    UI_PRIVATE_SOURCES,
    PUBLIC_IDENTITIES,
    API_PROVIDERS,
    ORCH_FLOW,
    OPS_MAPS,
    ALERT_CHANNELS,
    TESTS_DECLARED,
    MAIL_STACK,
    MESH_JSON,
    VPN_FRAMEWORK,
    ROUTING_DECL,
    NET_DECL,
    STORAGE_DECL,
    MESH_PEERS,
    CONTAINER_PROJECTS,
    REPOS_DECLARED,
    WEBAPPS_DECLARED,
    DEPLOY_ENGINES,
    SERVICES_PUBLIC,
    SERVICES_PRIVATE,
    C3_OPS_MESH_URLS,
    UI_TOP_BAR,
}

interface C3DataSource {
    /** The document's JSON text. */
    fun document(doc: C3Doc): String
}

object C3Data {
    val source: C3DataSource by lazy { platformDataSource() }
    fun document(doc: C3Doc): String = source.document(doc)
}
