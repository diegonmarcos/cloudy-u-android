package org.fossify.phone.perms

import android.app.Activity
import android.app.role.RoleManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.diegonmarcos.superapp.perms.Perms
import com.diegonmarcos.superapp.perms.PermsPages
import com.diegonmarcos.superapp.perms.PermsRequest
import com.diegonmarcos.superapp.perms.PermsSettings
import com.diegonmarcos.superapp.perms.rememberRawPermAsk
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.phone.sim.ConsoleCard
import org.fossify.phone.sim.ConsoleRow
import org.fossify.phone.sim.SimGrant

/**
 * #2102 Cloud Dialer's OWN request screen (build.json perms.first_run "own:DialerAskActivity.kt"): shown on first start and after an update that adds a
 * step ([DialerAsk.maybeShow]), it says what each permission is for and fires the real system requests in [DialerAskPlan]'s order, then the default phone
 * role, the special-access pages and the sim.secrets vault grant (asked in the background). A permanently denied step offers "Open app settings".
 */
class DialerAskActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        // shown once per step: a step added by a later update is the only thing that opens this again
        DialerAsk.markAsked(this, DialerAskPlan.STEPS.map { it.id })
        setContent { MaterialTheme { DialerAskScreen(dark, onDone = { finish() }) } }
    }

    companion object {
        const val TAG_SCREEN = "dialer_ask"
        const val TAG_GRANT_ALL = "dialer_ask_grant_all"
        const val TAG_SKIP = "dialer_ask_skip"
        const val TAG_STEP = "dialer_ask_step:"
        const val TAG_APP_SETTINGS = "dialer_ask_app_settings:"
    }
}

@Composable
private fun DialerAskScreen(dark: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val c: ThemeColors = ThemeBackground.colors(dark)
    var tick by remember { mutableIntStateOf(0) }
    var heldIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var vaultKnown by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf<List<AskStep>>(emptyList()) }
    var waitingSettings by remember { mutableStateOf(false) }
    val activity = ctx as? Activity

    LaunchedEffect(tick) {
        heldIds = withContext(Dispatchers.IO) {
            val vault = DialerAsk.vaultHeld(ctx)
            DialerAskPlan.STEPS.filter { DialerAsk.held(ctx, it) { vault } }.map { it.id }.toSet()
        }
        vaultKnown = true
    }
    DisposableEffect(activity) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.addObserver(obs)
        onDispose { (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.removeObserver(obs) }
    }

    fun next() { queue = queue.drop(1); tick++ }
    val rawAsk = rememberRawPermAsk { next() }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { next() }

    // the sequence: the head of the queue is requested; its answer (dialog result, role result, back from a settings page) pops it
    LaunchedEffect(queue.firstOrNull()?.id) {
        val s = queue.firstOrNull() ?: return@LaunchedEffect
        when (s.kind) {
            AskKind.RUNTIME -> {
                val missing = DialerAskPlan.applicable(s, Build.VERSION.SDK_INT).filter { ctx.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
                if (missing.isEmpty()) next() else rawAsk(missing.toTypedArray())
            }
            AskKind.ROLE -> {
                val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ctx.getSystemService(RoleManager::class.java) else null
                if (r == null || !r.isRoleAvailable(s.role) || r.isRoleHeld(s.role)) next() else roleLauncher.launch(r.createRequestRoleIntent(s.role))
            }
            AskKind.SPECIAL -> {
                val e = Perms.catalogue(ctx).byId(s.catalogueId)
                if (e != null && PermsSettings.open(ctx, e)) waitingSettings = true else next()
            }
            AskKind.VAULT -> { withContext(Dispatchers.IO) { SimGrant.request(ctx) }; next() }
        }
    }
    // back from a special-access page
    LaunchedEffect(tick) { if (waitingSettings && queue.isNotEmpty() && queue.first().kind == AskKind.SPECIAL) { waitingSettings = false; next() } }

    val missing = DialerAskPlan.missing { it.id in heldIds }
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.top, c.bottom))).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 12.dp).testTag(DialerAskActivity.TAG_SCREEN),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Cloud Dialer needs a few permissions", Modifier.padding(top = 12.dp), color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        KitStoreCaption("Each one says what it is for. Everything asked here is also a row on Configs > Perms.", color = c.inkDim)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ConsoleCard("What is needed", c, subtitle = if (vaultKnown) "${missing.size} of ${DialerAskPlan.STEPS.size} still missing" else "Checking") {
                DialerAskPlan.STEPS.forEach { s ->
                    val held = s.id in heldIds
                    val denied = !held && s.kind == AskKind.RUNTIME && DialerAskPlan.permanentlyDenied(
                        s.id in DialerAsk.asked(ctx), DialerAskPlan.applicable(s, Build.VERSION.SDK_INT).filter { ctx.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED },
                    ) { p -> PermsRequest.rationale(ctx, p) }
                    ConsoleRow(s.title, (if (held) "Granted. " else "Missing. ") + s.why, c, Modifier.testTag(DialerAskActivity.TAG_STEP + s.id))
                    if (!held) Row(horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap)) {
                        KitStoreQuick("Grant", KitStoreRow.BLUE_FILL, onClick = { queue = listOf(s) })
                        if (denied) KitStoreQuick("Open app settings", KitStoreRow.AMBER_FILL, Modifier.testTag(DialerAskActivity.TAG_APP_SETTINGS + s.id), onClick = { PermsPages.openAppInfo(ctx, ctx.packageName) })
                    }
                }
            }
        }
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap)) {
            KitStoreQuick("Grant everything", KitStoreRow.BLUE_FILL, Modifier.testTag(DialerAskActivity.TAG_GRANT_ALL), onClick = { queue = missing })
            KitStoreQuick(if (missing.isEmpty()) "Done" else "Not now", KitStoreRow.RULE, Modifier.testTag(DialerAskActivity.TAG_SKIP), onClick = onDone)
        }
    }
}
