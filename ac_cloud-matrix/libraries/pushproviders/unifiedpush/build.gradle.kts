import extension.setupDependencyInjection
import extension.testCommonDependencies

/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023, 2024 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */
plugins {
    id("io.element.android-library")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.element.android.libraries.pushproviders.unifiedpush"

    buildFeatures {
        buildConfig = true
    }

    // #2498 the embedded distributor's addresses: build.json::push names the fleet services, the fleet declaration holds their hosts.
    @Suppress("UNCHECKED_CAST")
    val push = (groovy.json.JsonSlurper().parse(rootProject.file("build.json")) as Map<String, Any>)["push"] as Map<String, String>
    @Suppress("UNCHECKED_CAST")
    val services = ((groovy.json.JsonSlurper().parse(rootProject.file("../aa_cloud-superapp/data/fleet-endpoints.json")) as Map<String, Any>)["fleet_endpoints"]
        as Map<String, Any>)["services"] as List<Map<String, Any>>
    fun service(key: String) = services.single { it["id"] == push.getValue(key) }
    val base = service("base_service")
    val stream = service("stream_service")
    defaultConfig {
        buildConfigField("String", "FLEET_NTFY_BASE_URL", "\"${base["public_scheme"]}://${base["public_domain"]}\"")
        buildConfigField("String", "FLEET_NTFY_STREAM_URL", "\"${stream["mesh_scheme"]}://${stream["mesh_dns"]}:${stream["mesh_port"]}\"")
        buildConfigField("String", "FLEET_NTFY_GATEWAY_URL", "\"${push.getValue("gateway_url")}\"")
    }
}

setupDependencyInjection()

dependencies {
    implementation(projects.features.enterprise.api)
    implementation(projects.libraries.androidutils)
    implementation(projects.libraries.core)
    implementation(projects.libraries.matrix.api)
    implementation(projects.libraries.push.api)
    implementation(projects.libraries.uiStrings)
    api(projects.libraries.troubleshoot.api)

    implementation(projects.libraries.pushstore.api)
    implementation(projects.libraries.pushproviders.api)
    implementation(projects.libraries.architecture)
    implementation(projects.libraries.core)
    implementation(projects.services.toolbox.api)

    implementation(projects.libraries.network)
    implementation(platform(libs.network.okhttp.bom))
    implementation(libs.network.okhttp.okhttp)
    implementation(platform(libs.network.retrofit.bom))
    implementation(libs.network.retrofit)

    implementation(libs.serialization.json)

    implementation(libs.androidx.corektx)
    // #2029 the fleet's background network gate (BackgroundNet).
    implementation(project(":libs:core"))

    // UnifiedPush library
    api(libs.unifiedpush)

    testCommonDependencies(libs)
    testImplementation(libs.kotlinx.collections.immutable)
    testImplementation(projects.features.enterprise.test)
    testImplementation(projects.libraries.matrix.test)
    testImplementation(projects.libraries.push.test)
    testImplementation(projects.libraries.pushproviders.test)
    testImplementation(projects.libraries.pushstore.test)
    testImplementation(projects.libraries.troubleshoot.test)
    testImplementation(projects.services.toolbox.test)
}
