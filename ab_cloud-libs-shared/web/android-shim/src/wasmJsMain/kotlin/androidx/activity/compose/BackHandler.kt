package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState



/**
 * #2216 S3 androidx.activity.compose.BackHandler for the browser: while [enabled], the browser's Back button (and the back gesture) calls [onBack]
 * instead of leaving the page, exactly as the system back does in the APK. One history entry is pushed per enabled handler: a Back press consumes it,
 * calls [onBack] and pushes the next one while the handler stays enabled; disabling or leaving the composition takes the entry back off.
 */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val current by rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        var handle: JsAny? = null
        var live = true
        fun rearm() {
            handle = com.diegonmarcos.fleet.shim.shimArm {
                handle = null
                current()
                if (live) rearm()
            }
        }
        rearm()
        onDispose { live = false; handle?.let { com.diegonmarcos.fleet.shim.shimDisarm(it) } }
    }
}
