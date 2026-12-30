/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.unifiedpush

import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.test.AN_EXCEPTION
import io.element.android.libraries.matrix.test.A_SECRET
import io.element.android.libraries.pushproviders.api.Distributor
import io.element.android.libraries.pushproviders.unifiedpush.registration.EndpointRegistrationHandler
import io.element.android.libraries.pushproviders.unifiedpush.registration.RegistrationResult
import io.element.android.tests.testutils.fake.FakeAndroidKeyStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DefaultRegisterUnifiedPushUseCaseTest {
    @Before
    fun setup() {
        FakeAndroidKeyStore.setup
    }

    @Test
    fun `test registration successful`() = runTest {
        val endpointRegistrationHandler = EndpointRegistrationHandler()
        val useCase = createDefaultRegisterUnifiedPushUseCase(
            endpointRegistrationHandler = endpointRegistrationHandler
        )
        val aDistributor = Distributor("aValue", "aName")
        launch {
            delay(100)
            endpointRegistrationHandler.registrationDone(RegistrationResult(A_SECRET, Result.success(Unit)))
        }
        val result = useCase.execute(aDistributor, A_SECRET)
        assertThat(result.isSuccess).isTrue()
    }

    @Test
    fun `test registration error`() = runTest {
        val endpointRegistrationHandler = EndpointRegistrationHandler()
        val useCase = createDefaultRegisterUnifiedPushUseCase(
            endpointRegistrationHandler = endpointRegistrationHandler
        )
        val aDistributor = Distributor("aValue", "aName")
        launch {
            delay(100)
            endpointRegistrationHandler.registrationDone(RegistrationResult(A_SECRET, Result.failure(AN_EXCEPTION)))
        }
        val result = useCase.execute(aDistributor, A_SECRET)
        assertThat(result.isSuccess).isFalse()
    }

    @Test
    fun `test registration timeout`() = runTest {
        val endpointRegistrationHandler = EndpointRegistrationHandler()
        val useCase = createDefaultRegisterUnifiedPushUseCase(
            endpointRegistrationHandler = endpointRegistrationHandler
        )
        val aDistributor = Distributor("aValue", "aName")
        val result = useCase.execute(aDistributor, A_SECRET)
        assertThat(result.isSuccess).isFalse()
    }

    @Test
    fun `the embedded distributor registers a pusher on the fleet ntfy without any distributor app`() = runTest {
        val pushers = mutableListOf<Triple<String, String, String>>()
        val endpoints = mutableListOf<String?>()
        val useCase = createDefaultRegisterUnifiedPushUseCase(
            endpointRegistrationHandler = EndpointRegistrationHandler(),
            newGatewayHandler = FakeUnifiedPushNewGatewayHandler { endpoint, gateway, secret ->
                pushers.add(Triple(endpoint, gateway, secret))
                Result.success(Unit)
            },
            unifiedPushStore = FakeUnifiedPushStore(
                storePushGatewayResult = { _, _ -> },
                storeUpEndpointResult = { _, endpoint -> endpoints.add(endpoint) },
            ),
        )
        assertThat(useCase.execute(FleetNtfy.distributor, A_SECRET).isSuccess).isTrue()
        val (endpoint, gateway, secret) = pushers.single()
        assertThat(secret).isEqualTo(A_SECRET)
        // ntfy rejects a pushkey that is not under its own base-url
        assertThat(endpoint).startsWith("https://rss.diegonmarcos.com/up")
        assertThat(endpoint).endsWith("?up=1")
        assertThat(gateway).endsWith("/_matrix/push/v1/notify")
        assertThat(endpoints).containsExactly(endpoint)
    }

    private fun TestScope.createDefaultRegisterUnifiedPushUseCase(
        endpointRegistrationHandler: EndpointRegistrationHandler,
        newGatewayHandler: UnifiedPushNewGatewayHandler = FakeUnifiedPushNewGatewayHandler(),
        unifiedPushStore: UnifiedPushStore = FakeUnifiedPushStore(),
    ): DefaultRegisterUnifiedPushUseCase {
        val context = InstrumentationRegistry.getInstrumentation().context
        return DefaultRegisterUnifiedPushUseCase(
            context = context,
            endpointRegistrationHandler = endpointRegistrationHandler,
            newGatewayHandler = newGatewayHandler,
            unifiedPushStore = unifiedPushStore,
        )
    }
}
