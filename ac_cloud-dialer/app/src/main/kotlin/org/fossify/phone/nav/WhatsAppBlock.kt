package org.fossify.phone.nav

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shortcut
import androidx.compose.material.icons.filled.Sms
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import org.fossify.phone.ui.DialerRoundButton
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
import android.telephony.TelephonyManager
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    const val TAG_OPEN = "dialer_keypad_wa_open"
    const val TAG_SMS = "dialer_keypad_sms"
    const val TAG_MESSAGE_CHIP = "dialer_wa_message_chip"
    const val TAG_LINK = "dialer_wa_link"
    const val TAG_ADD_NUMBER = "dialer_wa_add_number"
    const val TAG_ACTIONS = "dialer_wa_actions"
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

/**
 * The picked ISO region. Defaults from the active SIM (TelephonyManager simCountryIso and each active card's country), then the network's
 * country, then the device locale ([WhatsAppLink.pickIso]); never a fixed region. Shared by the block and the Keypad's number display.
 */
@Composable
fun rememberWhatsAppIso(): MutableState<String> {
    val ctx = LocalContext.current
    val st = rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (st.value.isEmpty()) st.value = withContext(Dispatchers.IO) {
            val tm = ctx.getSystemService(TelephonyManager::class.java)
            val cards = runCatching { SimReader(ctx).cards().filter { it.active }.map { it.country } }.getOrDefault(emptyList())
            WhatsAppLink.pickIso(listOf(runCatching { tm?.simCountryIso }.getOrNull()) + cards, runCatching { tm?.networkCountryIso }.getOrNull(), java.util.Locale.getDefault().country)
        }
    }
    return st
}

/** The country chip: flag and calling code of the picked region, a menu of every region on tap. Theme tokens only. */
@Composable
fun WaCountryChip(iso: MutableState<String>, c: ThemeColors, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    val prefix = WhatsAppLink.prefixFor(iso.value).orEmpty()
    Column(modifier) {
        Text(
            (WhatsAppLink.flag(iso.value) + " +" + prefix).trim(), color = c.ink, fontSize = KitStoreRow.body,
            modifier = Modifier.testTag(WhatsAppBlockSpec.TAG_PREFIX).clip(RoundedCornerShape(50)).background(c.tabStrip).clickable { menu = true }.padding(horizontal = 12.dp, vertical = 6.dp),
        )
        DropdownMenu(menu, { menu = false }) {
            WhatsAppLink.PREFIXES.forEach { (code, name, p) ->
                DropdownMenuItem(text = { Text(WhatsAppLink.flag(code) + "  " + name + "  +" + p) }, onClick = { iso.value = code; menu = false })
            }
        }
    }
}

/**
 * #2102 THE WhatsApp click-to-chat block, one component for the Keypad and Home. Header: the country chip (flag + code, default from the SIM) and the
 * number ([showNumber]; on Home an "Add number" chip opens a small editor when [editable]). Actions as the shared round icon buttons with labels
 * (Call when [onCall], WhatsApp, Share, Copy link, Shortcut, Save, Paste, Clear, SMS, then [extraActions]); an expandable "Add message" chip; a one-line
 * link preview; the saved numbers. The link is built by [WhatsAppLink].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WhatsAppBlock(
    c: ThemeColors, number: String, onNumber: (String) -> Unit, modifier: Modifier = Modifier, editable: Boolean = false,
    onCall: ((String) -> Unit)? = null, isoState: MutableState<String>? = null, showNumber: Boolean = true, extraActions: @Composable () -> Unit = {},
) {
    val ctx = LocalContext.current
    val isoHolder = isoState ?: rememberWhatsAppIso()
    val iso = isoHolder.value
    var message by rememberSaveable { mutableStateOf("") }
    var messageOpen by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val prefs = remember { runCatching { SafeEncryptedPrefs.prefs(ctx, SimManualStore.FILE) }.getOrNull() }
    var saved by remember { mutableStateOf(WhatsAppSaved.decode(prefs?.getString(WhatsAppBlockSpec.KEY_SAVED, ""))) }
    val prefix = WhatsAppLink.prefixFor(iso).orEmpty()
    val intl = WhatsAppLink.international(prefix, number)
    val link = WhatsAppLink.build(prefix, number, message)
    fun persist(l: List<String>) { saved = l; prefs?.edit()?.putString(WhatsAppBlockSpec.KEY_SAVED, WhatsAppSaved.encode(l))?.apply() }
    fun need(block: (String) -> Unit) { if (link == null) Toast.makeText(ctx, "Type a number first", Toast.LENGTH_SHORT).show() else block(link) }
    val has = link != null

    ConsoleCard("WhatsApp click-to-chat", c, modifier.testTag(WhatsAppBlockSpec.TAG), subtitle = "Opens wa.me; no account or contact needed") {
        if (showNumber) Row(horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap), verticalAlignment = Alignment.CenterVertically) {
            WaCountryChip(isoHolder, c)
            if (editable && (editing || number.isEmpty())) {
                if (editing) OutlinedTextField(
                    number, onNumber, Modifier.weight(1f).testTag(WhatsAppBlockSpec.TAG_NUMBER), placeholder = { KitStoreCaption("Number") },
                    textStyle = TextStyle(fontSize = KitStoreRow.body, color = c.onIsland), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                KitStoreQuick(if (editing) "Done" else "Add number", KitStoreRow.BLUE_FILL, Modifier.testTag(WhatsAppBlockSpec.TAG_ADD_NUMBER), onClick = { editing = !editing })
            } else {
                Text(number, Modifier.weight(1f).testTag(WhatsAppBlockSpec.TAG_NUMBER), color = c.onIsland, fontSize = KitStoreRow.body)
                if (editable) KitStoreQuick("Edit", KitStoreRow.RULE, onClick = { editing = true })
            }
        }
        FlowRow(Modifier.fillMaxWidth().testTag(WhatsAppBlockSpec.TAG_ACTIONS), horizontalArrangement = Arrangement.spacedBy(KitStoreRow.tight), verticalArrangement = Arrangement.spacedBy(KitStoreRow.tight)) {
            if (onCall != null) DialerRoundButton(Icons.Filled.Call, "Call", c, { if (number.isNotEmpty()) onCall(number) }, primary = true, enabled = number.isNotEmpty())
            DialerRoundButton(Icons.Filled.Chat, "WhatsApp", c, { need { WhatsAppActions.open(ctx, it) } }, primary = onCall == null, enabled = has, tag = WhatsAppBlockSpec.TAG_OPEN)
            DialerRoundButton(Icons.Filled.Share, "Share", c, { need { WhatsAppActions.share(ctx, it) } }, enabled = has)
            DialerRoundButton(Icons.Filled.Link, "Copy link", c, { need { copyToClipboard(ctx, "WhatsApp link", it, false) } }, enabled = has)
            DialerRoundButton(Icons.Filled.Shortcut, "Shortcut", c, { need { WhatsAppActions.pinShortcut(ctx, intl, it) } }, enabled = has)
            DialerRoundButton(Icons.Filled.BookmarkAdd, "Save", c, { if (intl.isEmpty()) Toast.makeText(ctx, "Type a number first", Toast.LENGTH_SHORT).show() else persist(WhatsAppSaved.add(saved, intl)) }, enabled = intl.isNotEmpty())
            DialerRoundButton(Icons.Filled.ContentPaste, "Paste", c, { WhatsAppActions.clip(ctx)?.let { SimVCard.number(it) }?.takeIf { it.isNotEmpty() }?.let(onNumber) })
            DialerRoundButton(Icons.Filled.Clear, "Clear", c, { onNumber(""); message = "" }, enabled = number.isNotEmpty() || message.isNotEmpty())
            DialerRoundButton(Icons.Filled.Sms, "SMS", c, { if (number.isNotEmpty()) WhatsAppActions.sms(ctx, number) }, enabled = number.isNotEmpty(), tag = WhatsAppBlockSpec.TAG_SMS)
            extraActions()
        }
        KitStoreQuick(if (messageOpen) "Hide message" else if (message.isEmpty()) "Add message" else "Message: " + message.take(18), KitStoreRow.RULE,
            Modifier.testTag(WhatsAppBlockSpec.TAG_MESSAGE_CHIP), onClick = { messageOpen = !messageOpen })
        if (messageOpen) OutlinedTextField(
            message, { message = it }, Modifier.fillMaxWidth().testTag(WhatsAppBlockSpec.TAG_MESSAGE), placeholder = { KitStoreCaption("Message (optional)") },
            textStyle = TextStyle(fontSize = KitStoreRow.body, color = c.onIsland), minLines = 2, maxLines = 5,
        )
        link?.let { KitStoreCaption(it.removePrefix("https://"), Modifier.testTag(WhatsAppBlockSpec.TAG_LINK), color = c.onIsland.copy(alpha = 0.6f)) }
        if (saved.isNotEmpty()) {
            ConsoleHeading("Saved numbers", c)
            saved.forEach { n ->
                ConsoleRow("+$n", "use", c, Modifier.testTag(WhatsAppBlockSpec.TAG_SAVED + n), onClick = { onNumber("+$n") },
                    trailing = { KitStoreQuick("Remove", KitStoreRow.RULE, onClick = { persist(WhatsAppSaved.remove(saved, n)) }) })
            }
        }
    }
}
