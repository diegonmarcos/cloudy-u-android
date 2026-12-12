package org.fossify.phone.perms

import com.diegonmarcos.superapp.perms.PermAction
import com.diegonmarcos.superapp.perms.PermItem
import com.diegonmarcos.superapp.perms.PermItemKind
import com.diegonmarcos.superapp.perms.PermState
import org.fossify.phone.sim.SimGrant

/** #2102 the rows Cloud Dialer adds to the shared Perms page (libs:perms AppPermsSection `extra`): the vault grant, never a jump to Cloud Account. */
object DialerPermsRows {
    /** [held]: true = granted, false = missing, null = Cloud Account did not answer. */
    fun simSecrets(held: Boolean?): PermItem = PermItem(
        id = SimGrant.ROW_ID, title = "Vault grant: ${SimGrant.GRANT}",
        reason = "Keeps each SIM's PIN and PUK in the Cloud Account vault. Granted from here, in the background.",
        icon = "security", kind = PermItemKind.SPECIAL,
        state = when (held) { true -> PermState.GRANTED; false -> PermState.DENIED; null -> PermState.UNKNOWN },
        detail = if (held == null) "Cloud Account did not answer: is it installed and updated?" else "",
        action = if (held == true) null else PermAction.GRANT,
    )

    /** Every catalogue id of the SIMs page's permissions: its Perms rows (parity-tested). */
    val SIM_PAGE_IDS: List<String> = listOf("phone_state", "phone_numbers", "fine_location", "coarse_location")
}
