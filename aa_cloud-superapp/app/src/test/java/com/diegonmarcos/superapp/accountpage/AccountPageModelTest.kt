package com.diegonmarcos.superapp.accountpage

import com.diegonmarcos.superapp.uikit.KitState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2159 the pure rules of the Account page: status words to kit states, labels, the "as of" line. */
class AccountPageModelTest {
    @Test fun `status words map to shapes and unknown is idle never ok`() {
        assertEquals(KitState.OK, AccountPageModel.stateOf("connected"))
        assertEquals(KitState.OK, AccountPageModel.stateOf("In_Sync"))
        assertEquals(KitState.WARN, AccountPageModel.stateOf("needs-ui"))
        assertEquals(KitState.WARN, AccountPageModel.stateOf("drift"))
        assertEquals(KitState.BAD, AccountPageModel.stateOf("failed"))
        assertEquals(KitState.BUSY, AccountPageModel.stateOf("syncing"))
        assertEquals(KitState.WARN, AccountPageModel.stateOf("newer_on_device"))
        assertEquals(KitState.IDLE, AccountPageModel.stateOf("not_connected"))
        assertEquals(KitState.IDLE, AccountPageModel.stateOf("something-new"))
        assertEquals(KitState.IDLE, AccountPageModel.stateOf(""))
    }

    @Test fun `action labels read as words`() {
        assertEquals("Sign in", AccountPageModel.actionLabel("sign-in"))
        assertEquals("Dry run", AccountPageModel.actionLabel("dryRun"))
        assertEquals("Sign out", AccountPageModel.actionLabel("sign_out"))
        assertEquals("Re-scan", AccountPageModel.actionLabel("Re-scan"))
    }

    @Test fun `rows say the provider kind reason and every id`() {
        assertEquals("oauth · consent expired · a@x.org, b@x.org", AccountPageModel.providerSecondary("oauth", "consent expired", listOf("a@x.org", "b@x.org")))
        assertEquals("repo", AccountPageModel.providerSecondary("repo", "", emptyList()))
        assertEquals("github · octo · proved by ssh-key · fp", AccountPageModel.identitySecondary(AccountIpc.Identity("github", "octo", "O", "ssh-key", "fp")))
        assertEquals("secrets 4 · synced · last 2026-12-16", AccountPageModel.sideLine("secrets", AccountIpc.SyncSide(4, "synced", "2026-12-16")))
        assertTrue(AccountPageModel.sideLine("configs", AccountIpc.SyncSide(0, "", "")).endsWith("never synced"))
    }

    @Test fun `the worst state wins for the app row`() {
        assertEquals(KitState.BAD, AccountPageModel.worst(KitState.OK, KitState.BAD))
        assertEquals(KitState.WARN, AccountPageModel.worst(KitState.WARN, KitState.OK))
        assertEquals(KitState.OK, AccountPageModel.worst(KitState.OK, KitState.OK))
    }

    @Test fun `the as-of line is never silent about a cache or a failed refresh`() {
        assertEquals("as of 2026-12-17 10:00", AccountPageModel.asOfLine("2026-12-17 10:00", false, 0))
        assertTrue(AccountPageModel.asOfLine("2026-12-17 10:00", true, 0L).contains("cached, read"))
        assertTrue(AccountPageModel.asOfLine("", false, 0).contains("unknown"))
        val (line, state) = AccountPageModel.banner("t", true, 0L, AccountIpc.Failure(AccountIpc.Why.NO_ANSWER, "Cloud Me did not answer"))
        assertTrue(line.contains("refresh failed, Cloud Me did not answer")); assertEquals(KitState.WARN, state)
        assertEquals(KitState.OK, AccountPageModel.banner("t", false, 0L, null).second)
    }
}
