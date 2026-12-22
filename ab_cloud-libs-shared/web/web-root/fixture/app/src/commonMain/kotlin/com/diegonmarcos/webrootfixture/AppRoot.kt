package com.diegonmarcos.webrootfixture

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.integerResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetDispatchers
import com.diegonmarcos.fleet.platform.fleetFormat
import org.json.JSONObject

/**
 * #2216 the web-root fixture's ONE root composable: the names a T2 screen file uses (Context, SharedPreferences, R, BuildConfig, org.json, Uri, Log,
 * Base64, Toast, BackHandler, the resource functions, LocalConfiguration) and the platform seams, compiled for the browser through the generated root.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val ctx: Context = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("fixture", Context.MODE_PRIVATE) }
    var opened by remember { mutableStateOf(start ?: BuildConfig.UI_DEFAULT_SECTION) }
    BackHandler(enabled = opened != BuildConfig.UI_DEFAULT_SECTION) { opened = BuildConfig.UI_DEFAULT_SECTION }
    val rows = remember { JSONObject(platform.docs.require("ui")).optJSONArray("bottom_nav")?.length() ?: 0 }
    val uri = Uri.parse("https://example.org/a?q=" + Uri.encode(ctx.getString(R.string.fixture_literal)))
    Log.i("fixture", "start=$start rows=$rows uri=$uri io=${FleetDispatchers.io} b64=" + Base64.encodeToString(BuildConfig.GIT_SHORT_SHA.encodeToByteArray(), Base64.NO_WRAP))
    Column(Modifier.padding(dimensionResource(R.dimen.pad_alias))) {
        Text(stringResource(R.string.greeting, stringResource(R.string.app_name)), color = colorResource(R.color.accent_alias))
        Text(stringResource(R.string.saving, 12) + " " + pluralStringResource(R.plurals.items, 2, 2) + " " + stringArrayResource(R.array.tabs).joinToString())
        Text("%.2f / %,d".fleetFormat(3.14159, 1234567) + " " + integerResource(R.integer.columns) + " " + LocalConfiguration.current.screenWidthDp)
        Text(stringResource(R.string.quoted) + stringResource(R.string.escaped) + stringResource(R.string.alias, "x") + prefs.getString("last", "") + opened)
        Image(painterResource(R.drawable.ic_fixture), contentDescription = null)
        if (BuildConfig.DEBUG) Toast.makeText(ctx, BuildConfig.VERSION_NAME, Toast.LENGTH_SHORT).show()
    }
}
