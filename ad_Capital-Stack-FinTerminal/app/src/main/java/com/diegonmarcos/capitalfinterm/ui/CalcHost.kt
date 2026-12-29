package com.diegonmarcos.capitalfinterm.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.capitalfinterm.calc.Market
import com.diegonmarcos.capitalfinterm.calc.MarketStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** #2465 the Android host of a PR or VL page: the runtime dataset in, a CSV out through the share sheet. */
@Composable
fun CalcHost(id: String, onOpenPage: (String) -> Unit) {
    val ctx = LocalContext.current
    val market by produceState(MarketStore.cached ?: Market()) { value = withContext(Dispatchers.IO) { MarketStore.load(ctx) } ?: value }
    CalcScreen(id, market, onOpenPage) { name, csv -> shareCsv(ctx, name, csv) }
}

private fun shareCsv(ctx: Context, name: String, csv: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_SUBJECT, name).putExtra(Intent.EXTRA_TEXT, csv)
    runCatching { ctx.startActivity(Intent.createChooser(send, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
