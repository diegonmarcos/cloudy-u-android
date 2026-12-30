package com.diegonmarcos.cloudwallet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.wallet.BusinessCard
import com.diegonmarcos.superapp.wallet.WalletColors
import com.diegonmarcos.superapp.wallet.WalletProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.PageTabs
import com.diegonmarcos.superapp.wallet.LinkVcard
import com.diegonmarcos.superapp.wallet.WalletHost
import com.diegonmarcos.superapp.wallet.WalletMode
import com.diegonmarcos.superapp.wallet.WalletPrefs
import com.diegonmarcos.superapp.wallet.WalletScreen
import com.diegonmarcos.superapp.wallet.WalletWebEnv

/** #2490 the web page of Cloud Wallet: the same WalletScreen MainActivity hosts, over the same declarations. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val docs = platform.docs
    // the business card (and its QR gallery) over the wallet, as on the phone; #card and #qr open them by address
    var card by remember { mutableStateOf(start == "card" || start == "qr") }
    val profile = remember {
        val json = Json.parseToJsonElement(docs.require("profile")).jsonObject
        fun field(key: String) = json[key]?.jsonPrimitive?.content.orEmpty()
        WalletProfile(field("name"), field("initials"), field("company"), field("location"), field("website"), field("titles"))
    }
    val env = remember {
        val store = platform.kv("wallet_store")
        val prefs = object : WalletPrefs {
            override fun getString(key: String) = store.getString(key)
            override fun putString(key: String, value: String) = store.putString(key, value)
            override fun getInt(key: String) = store.getInt(key, 0)
            override fun putInt(key: String, value: Int) = store.putInt(key, value)
            override fun clear() = store.keys().forEach { store.remove(it) }
        }
        WalletWebEnv(prefs, docs.require("wallet"), openMeApp = { platform.actions.openFleetApp("cloud-me") })
    }
    val host = remember {
        object : WalletHost {
            override val nav = NavDecl.parse(docs.require("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section"))
            override val linkVcards = LinkVcard.parse(docs.require("vcards"))

            override fun onOpenVcard() { card = true }
            override fun onCheckForUpdates() = Unit

            @Composable
            override fun Frame(current: String, open: (section: String) -> Unit, content: @Composable () -> Unit) {
                WalletFrame(nav, current, open, content)
            }

            @Composable
            override fun HomeGrid(sections: List<NavSection>, onOpen: (section: String, page: String) -> Unit) {
                WalletHomeGrid(sections, fleetColor("wallet_accent"), fleetColor("wallet_text"), onOpen)
            }

            /** #868 The Events section's pages as the fleet's page-tab strip, under the content's own top edge. */
            @Composable
            override fun PageStrip(pages: List<NavPage>, selectedId: String?, onSelect: (NavPage) -> Unit) {
                PageTabs(pages = pages, selectedId = selectedId, onSelect = onSelect, underTopChrome = false)
            }
        }
    }
    val mode = remember { mutableStateOf<WalletMode>(WalletMode.Idle) }
    MaterialTheme(darkColorScheme()) {
        Box(Modifier.fillMaxSize().background(fleetColor("wallet_bg"))) {
            // Me is not a page of this app: the phone launches Cloud Me, the web links to it
            if (start == "me") {
                Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text("Me is in Cloud Me", color = fleetColor("wallet_text"))
                    TextButton({ env.openMe() }) { Text("Open Cloud Me", color = fleetColor("wallet_accent")) }
                }
            } else {
                WalletScreen(mode, env, host, start.takeIf { it != "card" && it != "qr" })
                if (card) {
                    val colors = WalletColors(
                        bg = fleetColor("wallet_bg"), card = fleetColor("wallet_card"), text = fleetColor("wallet_text"),
                        accent = fleetColor("wallet_accent"), error = fleetColor("wallet_error"), tile = fleetColor("wallet_tile"),
                        scrim = fleetColor("wallet_scrim"), avatar = fleetColor("wallet_avatar"), frameStart = fleetColor("wallet_frame_start"),
                    )
                    BusinessCard(env, profile, colors, onClose = { card = false }, openGallery = start == "qr")
                }
            }
        }
    }
}
