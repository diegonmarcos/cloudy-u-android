/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.unifiedpush

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.pushproviders.api.Distributor
import io.element.android.libraries.pushproviders.unifiedpush.registration.EndpointRegistrationHandler
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.unifiedpush.android.connector.UnifiedPush
import kotlin.time.Duration.Companion.seconds

interface RegisterUnifiedPushUseCase {
    suspend fun execute(distributor: Distributor, clientSecret: String): Result<Unit>
}

@ContributesBinding(AppScope::class)
class DefaultRegisterUnifiedPushUseCase(
    @ApplicationContext private val context: Context,
    private val endpointRegistrationHandler: EndpointRegistrationHandler,
    private val newGatewayHandler: UnifiedPushNewGatewayHandler,
    private val unifiedPushStore: UnifiedPushStore,
) : RegisterUnifiedPushUseCase {
    override suspend fun execute(distributor: Distributor, clientSecret: String): Result<Unit> {
        if (distributor.value == FleetNtfy.distributor.value) return registerEmbedded(clientSecret)
        // Switching to a distributor app: stop listening for this session here.
        FleetNtfy.forget(context, clientSecret)
        UnifiedPush.saveDistributor(context, distributor.value)
        // This will trigger the callback
        // VectorUnifiedPushMessagingReceiver.onNewEndpoint
        UnifiedPush.register(context = context, instance = clientSecret)
        // Wait for VectorUnifiedPushMessagingReceiver.onNewEndpoint to proceed
        @Suppress("RunCatchingNotAllowed")
        return runCatching {
            withTimeout(30.seconds) {
                val result = endpointRegistrationHandler.state
                    .filter { it.clientSecret == clientSecret }
                    .first()
                    .result
                result.getOrThrow()
            }
        }
    }

    /** #2498 no broadcast round trip: the endpoint is our own ntfy topic, so the pusher is registered here and the stream started. */
    private suspend fun registerEmbedded(clientSecret: String): Result<Unit> {
        val endpoint = FleetNtfy.endpoint(FleetNtfy.topicFor(context, clientSecret))
        val gateway = BuildConfig.FLEET_NTFY_GATEWAY_URL
        unifiedPushStore.storePushGateway(clientSecret, gateway)
        return newGatewayHandler.handle(endpoint, gateway, clientSecret).onSuccess {
            unifiedPushStore.storeUpEndpoint(clientSecret, endpoint)
            FleetNtfyService.start(context)
        }
    }
}
