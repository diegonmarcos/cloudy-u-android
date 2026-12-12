package org.fossify.phone.configs

import android.content.Context

/** #2102 the one way a SIMs page line, card or action reaches Cloud Dialer's own Configs > Perms page (with the rows to highlight): never Cloud Account. */
object DialerPermsLink {
    fun open(ctx: Context, ids: Collection<String> = emptyList()) {
        ctx.startActivity(DialerConfigsActivity.intent(ctx, "perms", ids))
    }
}
