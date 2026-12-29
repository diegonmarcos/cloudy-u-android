package com.diegonmarcos.capitalfinterm.calc

import kotlin.random.Random

/** #2465 the PR and VL pages by id (the stack entry's `view`, build.json ui.stacks kind `calc`). */
object Calc {
    /** Keys a write leaves for the screen: a line to show, a page to open, text for the clipboard, a file to share. */
    const val MESSAGE = "_msg"
    const val GOTO = "_goto"
    const val COPY = "_copy"
    const val EXPORT = "_export"
    const val EXPORT_NAME = "_export_name"

    val VL = listOf("vl-cf-sim", "vl-cf-scen", "vl-cp-pricing", "vl-cp-market", "vl-biz-cf", "vl-biz-stmt", "vl-biz-wacc", "vl-re-liveable", "vl-re-rent")
    val PR = listOf("pr-bonds", "pr-equities", "pr-fx", "pr-options", "pr-structured")

    fun page(id: String, values: Map<String, String>, md: Market): List<Block> = when (id) {
        "pr-bonds" -> PrPages.bonds(Form(values), md)
        "pr-equities" -> PrPages.equities(Form(values), md)
        "pr-fx" -> FxPages.page(values, md)
        "pr-options" -> PrPages.options(Form(values))
        "pr-structured" -> PrPages.structured(Form(values))
        else -> VlPages.page(id, values, md)
    }

    fun set(id: String, values: Map<String, String>, key: String, value: String, md: Market): Map<String, String> =
        if (id.startsWith("vl-")) VlPages.set(values, key, value, md) else values + (key to value)

    fun act(id: String, values: Map<String, String>, action: String, md: Market, random: Random = Random.Default): Map<String, String> =
        if (action.startsWith("fx-")) FxPages.act(values, action, md, random) else if (id.startsWith("vl-")) VlPages.act(values, action, md) else values
}
