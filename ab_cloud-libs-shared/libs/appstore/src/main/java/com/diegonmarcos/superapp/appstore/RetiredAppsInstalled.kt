package com.diegonmarcos.superapp.appstore

import android.content.Context

// The phone's half of [RetiredApps]: the bundled declaration and which of its packages are still installed.

fun RetiredApps.load(ctx: Context): List<RetiredApps.Entry> =
    runCatching { ctx.assets.open(ASSET).bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())

/** The retired apps that are installed right now (the only ones the Store lists). */
fun RetiredApps.installed(ctx: Context, all: List<RetiredApps.Entry> = load(ctx)): List<RetiredApps.Entry> =
    all.filter { e -> runCatching { ctx.packageManager.getPackageInfo(e.pkg, 0); true }.getOrDefault(false) }
