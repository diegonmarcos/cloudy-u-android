package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.cloudc3.BuildConfig
import com.diegonmarcos.cloudc3.Declarations

/** #2203 the Android source of [C3Data]: the documents baked into BuildConfig at build time, unchanged. The wasm page declares its own platformDataSource().
 *  #2503 the provider libs:c3-stores finds through META-INF/services. */
class C3BuildDocs : C3DataSource {
    override fun document(doc: C3Doc): String = when (doc) {
        C3Doc.CONTAINERS_DECLARED -> Declarations.decodeChunks(BuildConfig.CONTAINERS_DECLARED_B64)
        C3Doc.UI_SECTIONS -> Declarations.decodeChunks(BuildConfig.UI_SECTIONS_B64)
        C3Doc.UI_BOTTOM_NAV -> BuildConfig.UI_BOTTOM_NAV
        C3Doc.UI_DEFAULT_SECTION -> BuildConfig.UI_DEFAULT_SECTION
        C3Doc.UI_ICON_DEFAULT -> BuildConfig.UI_ICON_DEFAULT
        C3Doc.UI_EXTERNAL_APPS -> Declarations.decode(BuildConfig.UI_EXTERNAL_APPS_B64)
        C3Doc.UI_ALIASES -> Declarations.decode(BuildConfig.UI_ALIASES_B64)
        C3Doc.UI_HOME -> Declarations.decode(BuildConfig.UI_HOME_B64)
        C3Doc.UI_TOP_BAR -> Declarations.decode(BuildConfig.UI_TOP_BAR_B64)
        C3Doc.ROUTES -> Declarations.decodeChunks(BuildConfig.ROUTES_B64)
        C3Doc.DECLARATIONS -> Declarations.decodeChunks(BuildConfig.DECLARATIONS_B64)
        C3Doc.UI_APPS_PAGE -> Declarations.decode(BuildConfig.UI_APPS_PAGE_B64)
        C3Doc.UI_TOPOLOGY -> Declarations.decode(BuildConfig.UI_TOPOLOGY_B64)
        C3Doc.INFRA_SLICE -> Declarations.decode(BuildConfig.INFRA_SLICE_B64)
        C3Doc.C3_OPS_BASE_URL -> BuildConfig.C3_OPS_BASE_URL
        C3Doc.FLEET_SLICE -> Declarations.decodeChunks(BuildConfig.FLEET_SLICE_B64)
        C3Doc.UI_PRIVATE_SOURCES -> Declarations.decode(BuildConfig.UI_PRIVATE_SOURCES_B64)
        C3Doc.PUBLIC_IDENTITIES -> Declarations.decode(BuildConfig.PUBLIC_IDENTITIES_B64)
        C3Doc.API_PROVIDERS -> Declarations.decodeChunks(BuildConfig.API_PROVIDERS_B64)
        C3Doc.ORCH_FLOW -> Declarations.decode(BuildConfig.ORCH_FLOW_B64)
        C3Doc.OPS_MAPS -> Declarations.decodeChunks(BuildConfig.OPS_MAPS_B64)
        C3Doc.ALERT_CHANNELS -> Declarations.decodeChunks(BuildConfig.ALERT_CHANNELS_B64)
        C3Doc.TESTS_DECLARED -> Declarations.decodeChunks(BuildConfig.TESTS_DECLARED_B64)
        C3Doc.MAIL_STACK -> Declarations.decode(BuildConfig.MAIL_STACK_B64)
        C3Doc.MESH_JSON -> Declarations.decode(BuildConfig.MESH_JSON_B64)
        C3Doc.VPN_FRAMEWORK -> Declarations.decodeChunks(BuildConfig.VPN_FRAMEWORK_B64)
        C3Doc.ROUTING_DECL -> Declarations.decodeChunks(BuildConfig.ROUTING_DECL_B64)
        C3Doc.STORAGE_DECL -> Declarations.decodeChunks(BuildConfig.STORAGE_DECL_B64)
        C3Doc.NET_DECL -> Declarations.decodeChunks(BuildConfig.NET_DECL_B64)
        C3Doc.MESH_PEERS -> Declarations.decodeChunks(BuildConfig.MESH_PEERS_B64)
        C3Doc.CONTAINER_PROJECTS -> Declarations.decode(BuildConfig.CONTAINER_PROJECTS_B64)
        C3Doc.C3_OPS_MESH_URLS -> BuildConfig.C3_OPS_MESH_URLS
        C3Doc.SERVICES_PUBLIC -> Declarations.decode(BuildConfig.SERVICES_PUBLIC_B64).ifBlank { "[]" }
        C3Doc.SERVICES_PRIVATE -> Declarations.decode(BuildConfig.SERVICES_PRIVATE_B64).ifBlank { "[]" }
        C3Doc.REPOS_DECLARED -> Declarations.decode(BuildConfig.REPOS_DECLARED_B64)
        C3Doc.WEBAPPS_DECLARED -> Declarations.decodeChunks(BuildConfig.WEBAPPS_DECLARED_B64)
        C3Doc.DEPLOY_ENGINES -> Declarations.decodeChunks(BuildConfig.DEPLOY_ENGINES_B64)
    }
}
