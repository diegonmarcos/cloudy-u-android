@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalWasmJsInterop::class)

// #2275 the default web build: what this app declares and what it still needs before its own screens run in a browser. Real facts only (app.js).
package com.diegonmarcos.fleet.webdefault

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.GroupTitle
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import kotlinx.browser.document
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun appJson(): String = js("JSON.stringify(window.__APP__)")

private fun JsonElement.text(key: String): String = jsonObject[key]?.jsonPrimitive?.content.orEmpty()

private val PALETTE = KitPalette(
    surface = Color(0xFF15181D), surfaceSelected = Color(0xFF232830), textPrimary = Color(0xFFE6E8EB),
    textSecondary = Color(0xFF9AA2AD), accent = Color(0xFF8AB4F8), hairline = Color(0xFF2A2F37), tileInk = Color(0xFF0B0D10),
)

fun main() {
    val app = Json.parseToJsonElement(appJson())
    val pages = app.jsonObject["pages"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
    val gaps = app.jsonObject["gaps"]?.jsonArray.orEmpty()
    ComposeViewport(document.body!!) {
        CloudKitTheme(PALETTE) {
            LazyColumn(Modifier.fillMaxSize().background(Color(0xFF0B0D10)).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    KitSectionHeader(app.text("name"), "The screens of this app do not run on the web yet. The Android app is the working edition.",
                        Modifier.padding(top = 12.dp))
                }
                if (pages.isNotEmpty()) item {
                    GroupTitle("Pages in the Android app")
                    KitCard { Text(pages.joinToString("  |  ")) }
                }
                item { GroupTitle("Still Android-only (${gaps.size})") }
                items(gaps) { g ->
                    KitCard { KitSettingsRow(g.text("title"), "${g.text("files")} source file(s), e.g. ${g.text("example")}\nWeb: ${g.text("web")}") }
                }
            }
        }
    }
}
