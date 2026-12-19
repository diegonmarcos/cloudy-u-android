package app.sterna.fleet

import android.content.Context
import android.net.Uri
import app.sterna.core.data.account.EndpointSyncReport
import app.sterna.core.data.account.FleetEndpointWiring
import app.sterna.core.data.account.PublishedEndpoint
import app.sterna.core.data.account.StoredAccount
import com.diegonmarcos.superapp.fleetendpoints.EndpointPolicy
import com.diegonmarcos.superapp.fleetendpoints.MailEndpointsContract

/**
 * #1090 The pull half of the endpoint contract: ask Cloud Account (the source of truth) for each fleet mail
 * account's mesh URL, public URL and the fleet bearer, and hand them to [FleetEndpointWiring]. BLOCKS (a
 * provider call): run it off the main thread. Nothing is typed in or built into Mail; an unreachable Account
 * leaves what was synced before in place.
 */
object MailEndpointSync {
    sealed class Outcome {
        data class Synced(val report: EndpointSyncReport) : Outcome()
        /** Cloud Account is not installed: the accounts keep what they have. */
        data object AccountMissing : Outcome()
        /** Account answered no (no grant, nothing declared, an unknown version) or did not answer. [why] is a fixed word, never a value. */
        data class Refused(val why: String) : Outcome()
    }

    /** #2159 a door host is installed: the SuperApp (new names) or Cloud Account (old names). */
    fun accountInstalled(ctx: Context): Boolean = com.diegonmarcos.superapp.fleetendpoints.android.AccountDoor.installed(ctx)

    fun pull(ctx: Context, wiring: FleetEndpointWiring, accounts: List<StoredAccount>, now: Long = System.currentTimeMillis()): Outcome {
        if (!accountInstalled(ctx)) return Outcome.AccountMissing
        val reply = com.diegonmarcos.superapp.perms.GrantRetry.ensureBundle(ctx, MailEndpointsContract.GRANT_ENDPOINTS) { com.diegonmarcos.superapp.fleetendpoints.android.AccountDoor.call(ctx, MailEndpointsContract.METHOD, null) } ?: return Outcome.Refused("no answer")
        if (!reply.getBoolean(MailEndpointsContract.KEY_OK)) return Outcome.Refused("not granted")
        var published = MailEndpointsContract.parse(reply.getString(MailEndpointsContract.KEY_JSON).orEmpty())
            ?: return Outcome.Refused("unreadable")
        // #2203 The public route's bearer rides only for a caller that ALSO holds the fleet.bearer grant (Account publishes it behind
        // GRANT_BEARER, separate from the endpoints grant). An answer without one means the grant is missing: it is asked once per process,
        // in the background, and the pull runs again. Without this the public gate header was removed and Caddy answered the Authelia 401.
        if (published.bearer.isBlank() && bearerAsked.add(ctx.packageName) &&
            com.diegonmarcos.superapp.perms.VaultGrants.request(ctx, MailEndpointsContract.GRANT_BEARER) == com.diegonmarcos.superapp.perms.VaultGrants.State.HELD) {
            com.diegonmarcos.superapp.fleetendpoints.android.AccountDoor.call(ctx, MailEndpointsContract.METHOD, null)
                ?.takeIf { it.getBoolean(MailEndpointsContract.KEY_OK) }
                ?.let { MailEndpointsContract.parse(it.getString(MailEndpointsContract.KEY_JSON).orEmpty()) }
                ?.let { published = it }
        }
        return Outcome.Synced(wiring.applySync(accounts, published.entries.map(::toPublished), published.bearer, now))
    }

    /** The packages that already asked for the bearer grant in this process (once each; tests clear it). */
    internal val bearerAsked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun toPublished(e: MailEndpointsContract.Entry) = PublishedEndpoint(e.email, e.mesh, e.public, EndpointPolicy.parse(e.policy))
}
