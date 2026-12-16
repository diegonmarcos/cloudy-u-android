package com.diegonmarcos.superapp.appstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2140 the host's scoped GitHub token: blank by default (anonymous, as #2131 shipped), and the quota line never carries it. */
class GhActionsAuth2140Test {
    @Test fun `no credential handed in means anonymous`() {
        assertEquals("", GhActions.githubToken())
        assertTrue(GhActions.quotaLine().startsWith("anonymous"))
    }

    @Test fun `the quota line never carries the token`() {
        val saved = GhActions.githubToken
        try {
            GhActions.githubToken = { "github_pat_SECRET_0123456789" }
            assertFalse(GhActions.quotaLine().contains("SECRET"))
        } finally { GhActions.githubToken = saved }
    }
}
