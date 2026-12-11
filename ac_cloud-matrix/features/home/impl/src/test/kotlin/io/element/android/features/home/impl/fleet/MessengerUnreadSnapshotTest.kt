/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.home.impl.fleet

import com.google.common.truth.Truth.assertThat
import io.element.android.features.home.impl.fleet.MessengerUnreadSnapshot.Entry
import org.junit.Test

/** #2093 Cloud Messenger's unread report: the room list's counters by name, exact past 200, marked-unread counts as 1, a room with none is not a row. */
class MessengerUnreadSnapshotTest {
    @Test
    fun `counters are exact and named`() {
        assertThat(MessengerUnreadSnapshot.unreadOf(Entry("Family", "!a:x", false, 1450L, false))).isEqualTo(1450L)
        assertThat(MessengerUnreadSnapshot.unreadOf(Entry("Ana", "!b:x", true, 0L, true))).isEqualTo(1L)
        assertThat(MessengerUnreadSnapshot.unreadOf(Entry("Quiet", "!c:x", false, 0L, false))).isEqualTo(0L)
    }

    @Test
    fun `a row names the link that opens its own room, with the session the deep link needs`() {
        val list = listOf(Entry("Family", "!a:x.org", false, 3L, false, "@me:x.org"), Entry("Ana", "!b:x.org", true, 1L, false, "@me:x.org"))
        val groups = MessengerUnreadSnapshot.toJson(list, 5L).getJSONArray("groups")
        val rooms = groups.getJSONObject(1).getJSONArray("rows").getJSONObject(0)
        assertThat(rooms.getString("target")).isEqualTo("room/%21a%3Ax.org/%40me%3Ax.org")
        assertThat(groups.getJSONObject(0).getJSONArray("rows").getJSONObject(0).getString("target")).isEqualTo("room/%21b%3Ax.org/%40me%3Ax.org")
    }
}
