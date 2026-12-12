package org.fossify.phone.sim

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.themebg.ThemeColors
import org.fossify.phone.helpers.rememberFleetDataset

/** Which SIM's page the SIMs tab shows (the SIM key; null = the All page); MainActivity's back clears it first. */
object SimsNavState {
    var selected: String? by mutableStateOf(null)
}

object SimSubPages {
    const val TAG_LIST_ROW = "dialer_sim_row:"
    const val TAG_DETAIL = "dialer_sim_detail"
    const val TAG_BACK = "dialer_sim_back"
    const val TAG_FIELD = "dialer_sim_field:"
    const val LABEL_WEIGHT = 0.4f
    const val CLIP_SENSITIVE = "android.content.extra.IS_SENSITIVE"
}

/** Long-press copy; a secret is flagged sensitive so the system hides it from the clipboard preview. */
fun copyToClipboard(ctx: Context, label: String, text: String, sensitive: Boolean) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(label, text)
    if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean(SimSubPages.CLIP_SENSITIVE, true) }
    cm.setPrimaryClip(clip)
    Toast.makeText(ctx, "Copied $label", Toast.LENGTH_SHORT).show()
}

/** The SIMs tab and Configs > SIM (#2102): the top-nav strip All | SIM n, and the section cards of the console ([SimsConsole]). */
@Composable
fun SimsOverviewPage(c: ThemeColors) = SimPermsGate(c) {
    val ctx = LocalContext.current
    val schema = rememberFleetDataset(SimSchema.DATASET) { SimSchema.parse(it) }
    val store = remember(schema) { schema?.let { SimManualStore(ctx, it) } }
    val data = rememberUsage()
    SimsConsole(data, store, schema, c)
}
