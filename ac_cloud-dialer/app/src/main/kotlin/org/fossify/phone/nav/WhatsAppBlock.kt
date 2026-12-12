package org.fossify.phone.nav

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.phone.sim.ActionRow
import org.fossify.phone.sim.ConsoleCard
import org.fossify.phone.sim.ConsoleHeading
import org.fossify.phone.sim.ConsoleRow
import org.fossify.phone.sim.SimManualStore
import org.fossify.phone.sim.SimReader
import org.fossify.phone.sim.SimVCard
import org.fossify.phone.sim.copyToClipboard

object WhatsAppBlockSpec {
    const val TAG = "dialer_whatsapp"
    const val TAG_PREFIX = "dialer_wa_prefix"
    const val TAG_NUMBER = "dialer_wa_number"
    const val TAG_MESSAGE = "dialer_wa_message"
    const val TAG_SAVED = "dialer_wa_saved:"
    /** The saved numbers live in the SIM fields store (already declared in the fleet config), under this key. */
    const val KEY_SAVED = "whatsapp.saved"
    /** Action ids, in the order the two rows draw them. */
    val ACTIONS: List<String> = listOf("open", "share", "copy", "shortcut", "save", "paste", "clear", "call", "sms")
}

internal object WhatsAppActions {
    fun installed(ctx: Context): List<String> = WhatsAppOpen.PACKAGES.filter { p -> runCatching { ctx.packageManager.getPackageInfo(p, 0) }.isSuccess }

    private fun view(link: String, pkg: String?) = Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply { pkg?.let { setPackage(it) }; addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    fun open(ctx: Context, link: String) {
        val i = when (val p = WhatsAppOpen.plan(installed(ctx))) {
            is WhatsAppOpen.Plan.Browser -> view(link, null)
            is WhatsAppOpen.Plan.Direct -> view(link, p.pkg)
            is WhatsAppOpen.Plan.Chooser -> Intent.createChooser(view(link, p.pkgs[0]), "Open with")
                .putExtra(Intent.EXTRA_INITIAL_INTENTS, p.pkgs.drop(1).map { view(link, it) }.toTypedArray()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(i) }.onFailure { Toast.makeText(ctx, "No app can open the link", Toast.LENGTH_SHORT).show() }
    }

    fun share(ctx: Context, link: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
        runCatching { ctx.startActivity(Intent.createChooser(i, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun pinShortcut(ctx: Context, intl: String, link: String) {
        val sm = ctx.getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { Toast.makeText(ctx, "This launcher cannot pin shortcuts", Toast.LENGTH_SHORT).show(); return }
        val info = ShortcutInfo.Builder(ctx, "wa_$intl").setShortLabel("WhatsApp +$intl").setLongLabel("WhatsApp chat with +$intl")
            .setIcon(Icon.createWithResource(ctx, ctx.applicationInfo.icon)).setIntent(view(link, null).setAction(Intent.ACTION_VIEW)).build()
        runCatching { sm.requestPinShortcut(info, null) }.onFailure { Toast.makeText(ctx, "Could not pin the shortcut", Toast.LENGTH_SHORT).show() }
    }

    fun clip(ctx: Context): String? =
        ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()

    fun sms(ctx: Context, number: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** The picked ISO region, defaulting from the active SIM's country (else the device locale, else ES). Shared by the block and the Keypad's own WhatsApp button. */
@Composable
fun rememberWhatsAppIso(): MutableState<String> {
    val ctx = LocalContext.current
    val st = rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (st.value.isEmpty()) st.value = withContext(Dispatchers.IO) {
            runCatching { SimReader(ctx).cards().firstOrNull { it.active && !it.country.isNullOrBlank() }?.country }.getOrNull()
        }?.uppercase()?.takeIf { WhatsAppLink.prefixFor(it) != null } ?: java.util.Locale.getDefault().country.takeIf { WhatsAppLink.prefixFor(it) != null } ?: "ES"
    }
    return st
}

/**
 * #2102 THE WhatsApp click-to-chat block, one component for the Keypad and Home: a country-prefix picker (default from the SIM country), the
 * number ([number] is the keypad's dialed number, or an own field when [editable]), an optional message, then Open / Share / Copy / Shortcut and
 * Save / Paste / Clear (plus Call and SMS when [onCall] is given), and the saved numbers. The link is built by [WhatsAppLink].
 */
@Composable
fun WhatsAppBlock(c: ThemeColors, number: String, onNumber: (String) -> Unit, modifier: Modifier = Modifier, editable: Boolean = false, onCall: ((String) -> Unit)? = null, isoState: MutableState<String>? = null) {
    val ctx = LocalContext.current
    var iso by (isoState ?: rememberWhatsAppIso())
    var message by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val prefs = remember { runCatching { SafeEncryptedPrefs.prefs(ctx, SimManualStore.FILE) }.getOrNull() }
    var saved by remember { mutableStateOf(WhatsAppSaved.decode(prefs?.getString(WhatsAppBlockSpec.KEY_SAVED, ""))) }
    val prefix = WhatsAppLink.prefixFor(iso).orEmpty()
    val intl = WhatsAppLink.international(prefix, number)
    val link = WhatsAppLink.build(prefix, number, message)
    fun persist(l: List<String>) { saved = l; prefs?.edit()?.putString(WhatsAppBlockSpec.KEY_SAVED, WhatsAppSaved.encode(l))?.apply() }
    fun need(block: (String) -> Unit) { if (link == null) Toast.makeText(ctx, "Type a number first", Toast.LENGTH_SHORT).show() else block(link) }

    ConsoleCard("WhatsApp click-to-chat", c, modifier.testTag(WhatsAppBlockSpec.TAG), subtitle = "Opens wa.me; no account or contact needed") {
        Row(horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap), verticalAlignment = Alignment.CenterVertically) {
            Column {
                KitStoreQuick("+$prefix $iso ▾", KitStoreRow.BLUE_FILL, Modifier.testTag(WhatsAppBlockSpec.TAG_PREFIX), onClick = { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    WhatsAppLink.PREFIXES.forEach { (code, name, p) ->
                        DropdownMenuItem(text = { Text("$name  +$p") }, onClick = { iso = code; menu = false })
                    }
                }
            }
            if (editable) OutlinedTextField(
                number, onNumber, Modifier.weight(1f).testTag(WhatsAppBlockSpec.TAG_NUMBER), label = { KitStoreCaption("Number") },
                textStyle = TextStyle(fontSize = KitStoreRow.body, color = c.onIsland), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            ) else Text(number.ifEmpty { "dial a number above" }, Modifier.weight(1f).testTag(WhatsAppBlockSpec.TAG_NUMBER), color = c.onIsland, fontSize = KitStoreRow.body)
        }
        OutlinedTextField(
            message, { message = it }, Modifier.fillMaxWidth().testTag(WhatsAppBlockSpec.TAG_MESSAGE), label = { KitStoreCaption("Message (optional)") },
            textStyle = TextStyle(fontSize = KitStoreRow.body, color = c.onIsland), maxLines = 3,
        )
        ConsoleRow("Link", link?.removePrefix("https://") ?: "n/a (type a number first)", c)
        ActionRow {
            KitStoreQuick("Open", KitStoreRow.UP, onClick = { need { WhatsAppActions.open(ctx, it) } })
            KitStoreQuick("Share", KitStoreRow.BLUE_FILL, onClick = { need { WhatsAppActions.share(ctx, it) } })
            KitStoreQuick("Copy", KitStoreRow.RULE, onClick = { need { copyToClipboard(ctx, "WhatsApp link", it, false) } })
            KitStoreQuick("Shortcut", KitStoreRow.RULE, onClick = { need { WhatsAppActions.pinShortcut(ctx, intl, it) } })
        }
        ActionRow {
            KitStoreQuick("Save", KitStoreRow.RULE, onClick = { if (intl.isEmpty()) Toast.makeText(ctx, "Type a number first", Toast.LENGTH_SHORT).show() else persist(WhatsAppSaved.add(saved, intl)) })
            KitStoreQuick("Paste", KitStoreRow.RULE, onClick = { WhatsAppActions.clip(ctx)?.let { SimVCard.number(it) }?.takeIf { it.isNotEmpty() }?.let(onNumber) })
            KitStoreQuick("Clear", KitStoreRow.RULE, onClick = { onNumber(""); message = "" })
            if (onCall != null) KitStoreQuick("Call", KitStoreRow.UP, onClick = { if (number.isNotEmpty()) onCall(number) })
            KitStoreQuick("SMS", KitStoreRow.RULE, onClick = { if (number.isNotEmpty()) WhatsAppActions.sms(ctx, number) })
        }
        if (saved.isNotEmpty()) {
            ConsoleHeading("Saved numbers", c)
            saved.forEach { n ->
                ConsoleRow("+$n", "use", c, Modifier.testTag(WhatsAppBlockSpec.TAG_SAVED + n), onClick = { onNumber("+$n") },
                    trailing = { KitStoreQuick("Remove", KitStoreRow.RULE, onClick = { persist(WhatsAppSaved.remove(saved, n)) }) })
            }
        }
    }
}
