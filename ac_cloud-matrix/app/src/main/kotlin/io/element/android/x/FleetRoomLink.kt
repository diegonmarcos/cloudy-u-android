/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.x

import com.diegonmarcos.superapp.devtools.PageLink
import java.net.URLEncoder

/**
 * #2093 The row tap of the SuperApp's Notify > Boards > Inboxes (`extapp:cloud-matrix#page:room/<room>/<session>`, the intent extra
 * shortcut_action) as the deep link this app already opens (`elementx://open/<session>/<room>`, DefaultDeeplinkParser). Pure.
 */
object FleetRoomLink {
    fun toDeepLink(l: PageLink.Link?): String? {
        if (l == null || l.kind != "room") return null
        val room = l.seg(0)
        val session = l.seg(1)
        if (room.isBlank() || session.isBlank()) return null
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        return "elementx://open/${enc(session)}/${enc(room)}"
    }
}
