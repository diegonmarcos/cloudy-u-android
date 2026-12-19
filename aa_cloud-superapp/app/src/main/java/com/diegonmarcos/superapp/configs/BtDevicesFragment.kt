package com.diegonmarcos.superapp.configs

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.os.bundleOf
import com.diegonmarcos.superapp.network.BtDevices
import com.diegonmarcos.superapp.ui.LauncherPalette
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSelectableTile
import com.diegonmarcos.superapp.uikit.KitTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * #2209 Configs > Cloud > Fleet > Buds | Watch | Ring | Others (pages `config/buds`, `config/watch`, `config/ring`, `config/others`):
 * the paired Bluetooth devices of one kind with connection, battery and last seen, read from Android ([BtDevices.read] over the
 * status strip's [com.diegonmarcos.superapp.network.BtLinks]). A declared empty state when none is paired; BLUETOOTH_CONNECT is the
 * `bt_connect` entry of build.json perms.needs, asked here when missing. One fragment, the kind is its argument.
 */
class BtDevicesFragment : KitComposeFragment() {

    private var state by mutableStateOf<BtDevices.State?>(null)
    private val askBluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { state = null }

    private val kind: BtDevices.Kind get() = BtDevices.Kind.values().firstOrNull { it.id == arguments?.getString(ARG_KIND) } ?: BtDevices.Kind.OTHERS

    override fun palette() = LauncherPalette.kit(requireContext())

    @Composable
    override fun Content() {
        val ctx = requireContext()
        LaunchedEffect(state == null) {
            while (true) {
                state = withContext(Dispatchers.IO) { BtDevices.read(ctx) }
                delay(5_000L)
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            KitSectionHeader(kind.title, "Paired devices of this kind: connection, battery and last seen", Modifier.testTag(KitTags.header("btdevices:${kind.id}")))
            when (val s = state) {
                null -> Unit
                BtDevices.State.NeedsPermission -> KitSelectableTile("Allow Bluetooth", "Nearby devices (Bluetooth) is not granted, so the paired list cannot be read. Tap to ask.", false,
                    onClick = { askBluetooth.launch(android.Manifest.permission.BLUETOOTH_CONNECT) }, modifier = Modifier.testTag(KitTags.tile("btdevices:grant")))
                BtDevices.State.AdapterOff -> KitSelectableTile("Bluetooth is off", "Turn Bluetooth on to list ${kind.title.lowercase()}.", false, onClick = {}, modifier = Modifier.testTag(KitTags.tile("btdevices:off")))
                is BtDevices.State.Ready -> {
                    val rows = BtDevices.of(kind, s.devices)
                    BtDevices.emptyText(kind, rows)?.let {
                        KitSelectableTile(it, "Pair it in Android's Bluetooth settings; it appears here.", false, onClick = {}, modifier = Modifier.testTag(KitTags.tile("btdevices:empty")))
                    }
                    for (r in rows) {
                        KitSelectableTile(r.name, BtDevices.line(r), r.connected, onClick = {}, modifier = Modifier.testTag(KitTags.tile("btdevices:${r.address}")))
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    companion object {
        private const val ARG_KIND = "kind"
        fun newInstance(kind: BtDevices.Kind) = BtDevicesFragment().apply { arguments = bundleOf(ARG_KIND to kind.id) }
    }
}
