package com.diegonmarcos.cloudcalc.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.measure.LfLibrary
import com.diegonmarcos.cloudcalc.measure.LfParse
import com.diegonmarcos.cloudcalc.measure.LfReader
import com.diegonmarcos.cloudcalc.measure.LfSerial
import com.diegonmarcos.cloudcalc.measure.UsbChip
import com.diegonmarcos.cloudcalc.measure.LfTag
import com.diegonmarcos.cloudcalc.measure.Em4100
import com.diegonmarcos.superapp.bluetooth.BtSerial
import com.diegonmarcos.superapp.bluetooth.BtSerialLink
import com.diegonmarcos.superapp.perms.PermsNeeds
import com.diegonmarcos.superapp.perms.PermsUsb
import com.diegonmarcos.superapp.perms.rememberPermsAsk

// #1407 Measure > LF-RFID-Tags. The phone's NFC radio is 13.56 MHz only, so 125/134 kHz tags go through a USB-OTG reader.
// LfLink opens a reader over USB (CDC-ACM, CH340, CP210x: :measure's LfSerial init transfers), Bluetooth SPP or BLE UART (Nordic UART);
// it is process-wide so a tab switch keeps the connection. The maths and parsing are :measure's LfRfid.kt (JVM-tested, PIT-mutated).

/** One open link to a reader: USB serial, Bluetooth SPP or BLE UART. Bytes in arrive through LfLink.onBytes. */
internal interface LfTransport { fun write(b: ByteArray); fun close() }

internal class UsbTransport(private val c: UsbDeviceConnection, private val out: UsbEndpoint, inp: UsbEndpoint) : LfTransport {
    @Volatile private var open = true
    init {
        Thread {
            val b = ByteArray(512)
            while (open) { val n = c.bulkTransfer(inp, b, b.size, 300); if (n > 0) LfLink.onBytes(b.copyOf(n)) }
        }.apply { isDaemon = true; start() }
    }
    override fun write(b: ByteArray) { Thread { c.bulkTransfer(out, b, b.size, 1000) }.start() }
    override fun close() { open = false; c.close() }
}

private fun BtSerialLink.asTransport() = object : LfTransport { override fun write(b: ByteArray) = this@asTransport.write(b); override fun close() = this@asTransport.close() }

/** A reader the tab can connect to: a USB device or a paired Bluetooth device. */
data class LfEndpoint(val label: String, val reader: LfReader, val usb: UsbDevice? = null, val bt: BluetoothDevice? = null)

object LfLink {
    var connected by mutableStateOf<LfEndpoint?>(null); private set
    var reader by mutableStateOf<LfReader?>(null); private set
    var status by mutableStateOf("No reader attached")
    var lastTag by mutableStateOf<LfTag?>(null)
    val log = mutableStateListOf<String>()
    val library = mutableStateListOf<LfTag>()
    private var link: LfTransport? = null
    private val buf = StringBuilder()
    private var raw = ByteArray(0)

    private fun bulkPair(i: UsbInterface): Pair<UsbEndpoint, UsbEndpoint>? {
        val eps = (0 until i.endpointCount).map { i.getEndpoint(it) }.filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        val inp = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_IN } ?: return null
        val out = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT } ?: return null
        return inp to out
    }

    @SuppressLint("MissingPermission")
    fun endpoints(ctx: Context, btAllowed: Boolean): List<LfEndpoint> {
        val usb = runCatching {
            ctx.getSystemService(UsbManager::class.java)?.deviceList?.values?.filter { d -> (0 until d.interfaceCount).any { bulkPair(d.getInterface(it)) != null } }
        }.getOrNull().orEmpty().map { d ->
            val r = LfSerial.reader(d.vendorId, d.productId, d.productName)
            LfEndpoint("USB ${r.label} (${LfSerial.chip(d.vendorId).name})", r, usb = d)
        }
        val bt = if (!btAllowed) emptyList() else runCatching {
            ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().map { d ->
                LfEndpoint("Bluetooth ${d.name ?: d.address}", LfSerial.reader(0, 0, d.name).let { if (it == LfReader.FLIPPER) LfReader.EM_SERIAL else it }, bt = d)
            }
        }.getOrNull().orEmpty()
        return usb + bt
    }

    fun connect(ctx: Context, e: LfEndpoint) {
        e.usb?.let { d -> if (!PermsUsb.granted(ctx, d)) { status = "Asking for USB permission"; PermsUsb.request(ctx, d) { ok -> if (ok) { connect(ctx, e) } else { status = "USB permission denied" } }; return } }
        disconnect()
        status = "Connecting to ${e.label}"
        if (e.usb != null) openUsb(ctx, e) else Thread { openBt(ctx, e) }.start()
    }

    private fun openUsb(ctx: Context, e: LfEndpoint) {
        val d = e.usb!!
        val c = ctx.getSystemService(UsbManager::class.java)?.openDevice(d) ?: run { status = "Could not open the reader"; return }
        val ifaces = (0 until d.interfaceCount).map { d.getInterface(it) }
        val data = ifaces.firstOrNull { bulkPair(it) != null } ?: run { c.close(); status = "No serial interface"; return }
        ifaces.forEach { c.claimInterface(it, true) }
        val chip = LfSerial.chip(d.vendorId)
        // CDC-ACM line state goes to the control (communication) interface; CP210x takes its own interface number.
        val ctrlIface = if (chip == UsbChip.CDC_ACM) (ifaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_COMM } ?: data).id else data.id
        for (t in LfSerial.init(chip, LfSerial.baud(e.reader), ctrlIface)) {
            val payload = t.data.toByteArray()
            c.controlTransfer(t.type, t.request, t.value, t.index, payload.takeIf { it.isNotEmpty() }, payload.size, 500)
        }
        val (i, o) = bulkPair(data)!!
        attach(e, UsbTransport(c, o, i))
    }

    @SuppressLint("MissingPermission")
    private fun openBt(ctx: Context, e: LfEndpoint) {
        val d = e.bt!!
        val closed = { status = "Bluetooth link closed" }
        if (d.type == BluetoothDevice.DEVICE_TYPE_LE) {
            BtSerial.openBleUart(ctx, d, uuid(LfSerial.NUS_SERVICE), uuid(LfSerial.NUS_RX), uuid(LfSerial.NUS_TX), uuid(LfSerial.CCCD), LfSerial::chunks, ::onBytes, closed) { l ->
                if (l != null) attach(e, l.asTransport()) else status = "${e.label}: no BLE UART (Nordic UART) service"
            }
            return
        }
        runCatching { attach(e, BtSerial.openSpp(d, uuid(LfSerial.SPP), ::onBytes, closed).asTransport()) }
            .onFailure { status = "${e.label}: Bluetooth serial failed (${it.message})" }
    }

    private fun attach(e: LfEndpoint, t: LfTransport) { link = t; connected = e; reader = e.reader; status = "${e.label} connected" }

    fun onBytes(b: ByteArray) {
        if (reader == LfReader.EM_SERIAL) {
            raw = (raw + b).takeLast(64).toByteArray()
            Em4100.parseRdm6300(raw)?.let { id -> lastTag = LfParse.em(id); raw = ByteArray(0); return }
        }
        synchronized(buf) {
            buf.append(String(b, Charsets.UTF_8))
            while (buf.contains('\n')) {
                val line = buf.substring(0, buf.indexOf('\n')).trimEnd('\r'); buf.delete(0, buf.indexOf('\n') + 1)
                log.add(line); if (log.size > 200) log.removeAt(0)
                LfParse.parse(log.takeLast(12).joinToString("\n"))?.let { lastTag = it }
            }
        }
    }

    fun send(cmd: String) {
        val l = link ?: run { status = "Connect a reader first"; return }
        val r = reader ?: return
        if (cmd.isEmpty()) return
        log.add("> $cmd")
        l.write((cmd + r.eol.ifEmpty { "\n" }).toByteArray())
    }

    fun disconnect() { link?.close(); link = null; connected = null; reader = null; status = "No reader attached" }

    fun load(ctx: Context) {
        if (library.isNotEmpty()) return
        prefs(ctx).getString("tags", null)?.let { runCatching { library.addAll(LfLibrary.fromJson(it)) } }
    }

    fun save(ctx: Context) = prefs(ctx).edit().putString("tags", LfLibrary.toJson(library.toList())).apply()
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cloud_calc_lfrfid", Context.MODE_PRIVATE)
}

@Composable
private fun AndroidReaderCard() {
    val ctx = LocalContext.current
    var btMissing by remember { mutableStateOf(PermsNeeds.missing(ctx, "bluetooth")) }
    var list by remember { mutableStateOf(LfLink.endpoints(ctx, btMissing.isEmpty())) }
    val ask = rememberPermsAsk { btMissing = PermsNeeds.missing(ctx, "bluetooth"); list = LfLink.endpoints(ctx, btMissing.isEmpty()) }
    Text(LfLink.status, style = MaterialTheme.typography.titleSmall)
    if (LfLink.connected == null) {
        if (list.isEmpty()) Text(
            "No reader found. Plug one in with a USB-OTG adapter, or pair it in Bluetooth settings:\n" +
                "- Proxmark3 (RDV4 / Easy, Iceman firmware) over USB, or its Blue Shark / HC-05 Bluetooth add-on: read, decode, clone and write T5577.\n" +
                "- Flipper Zero over USB (its Bluetooth serial speaks RPC, not the CLI): read, write and emulate EM4100 / HID.\n" +
                "- RDM6300 or a USB EM4100 reader (CDC, CH340 or CP210x serial), or a BLE UART (Nordic UART) module: read EM4100 IDs only.",
            fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { list = LfLink.endpoints(ctx, btMissing.isEmpty()) }) { Text("Refresh") }
            if (btMissing.isNotEmpty()) OutlinedButton(onClick = { ask(btMissing) }) { Text("Allow Bluetooth") }
        }
        list.forEach { e -> Button(onClick = { LfLink.connect(ctx.applicationContext, e) }) { Text("Connect ${e.label}") } }
    } else OutlinedButton(onClick = { LfLink.disconnect() }) { Text("Disconnect") }
}

@Composable
fun LfRfidMode(mode: Declarations.Mode) {
    val ctx = LocalContext.current
    val host = remember { LfLink.load(ctx.applicationContext); AndroidLfHost(ctx) }
    LfRfidPage(mode, host)
}

/** The APK's reader link: USB, Bluetooth SPP or BLE UART through [LfLink], the library in this app's preferences. */
internal class AndroidLfHost(private val ctx: Context) : LfHost {
    override val reader get() = LfLink.reader
    override var lastTag: LfTag?
        get() = LfLink.lastTag
        set(value) { LfLink.lastTag = value }
    override val log: List<String> get() = LfLink.log
    override val library: List<LfTag> get() = LfLink.library

    @Composable override fun ReaderCard() = AndroidReaderCard()
    override fun send(cmd: String) = LfLink.send(cmd)
    override fun add(tags: List<LfTag>) { LfLink.library.addAll(tags); LfLink.save(ctx) }
    override fun removeAt(index: Int) { LfLink.library.removeAt(index); LfLink.save(ctx) }
    override fun share(body: String, mime: String) =
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT, body), "Export LF tags"))

    @Composable override fun rememberImport(onText: (Result<String>) -> Unit): () -> Unit {
        val import = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            onText(runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } })
        }
        return { import.launch("*/*") }
    }
}

private fun uuid(text: String): java.util.UUID = java.util.UUID.fromString(text)
