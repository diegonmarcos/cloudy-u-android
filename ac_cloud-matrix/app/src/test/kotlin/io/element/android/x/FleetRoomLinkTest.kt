/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.x

import com.diegonmarcos.superapp.devtools.PageLink
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** #2093 A row tap of the SuperApp's Inboxes board opens the exact room: the page link becomes the elementx deep link with the session first. */
class FleetRoomLinkTest {
    @Test
    fun `a room link becomes the deep link, session then room`() {
        val link = PageLink.parse("page:room/%21abc%3Ax.org/%40me%3Ax.org")
        assertThat(FleetRoomLink.toDeepLink(link)).isEqualTo("elementx://open/%40me%3Ax.org/%21abc%3Ax.org")
    }

    @Test
    fun `a link without its session, another kind or nothing opens nothing`() {
        assertThat(FleetRoomLink.toDeepLink(PageLink.parse("page:room/%21abc%3Ax.org"))).isNull()
        assertThat(FleetRoomLink.toDeepLink(PageLink.parse("page:folder/a/b"))).isNull()
        assertThat(FleetRoomLink.toDeepLink(null)).isNull()
    }
}
