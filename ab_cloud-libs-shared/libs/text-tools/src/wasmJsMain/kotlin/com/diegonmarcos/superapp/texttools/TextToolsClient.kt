package com.diegonmarcos.superapp.texttools

/**
 * #2367 the browser's TextToolsClient, same public API as the Android binder client (src/main): the engines, their settings and the
 * credential are held by an app on the phone (Cloud Keyboard), which a browser cannot bind, so every call answers [NOT_ON_WEB].
 */
class TextToolsClient(@Suppress("UNUSED_PARAMETER") context: Any? = null) {
    fun isConnected(): Boolean = false
    fun isServingAppInstalled(): Boolean = false
    fun enhance(text: String, styleId: String = TextTools.STYLE_CONFIGURED): TextTools.Result = refused()
    fun translate(text: String, targetTag: String = TextTools.TARGET_CONFIGURED): TextTools.Result = refused()
    fun summarise(text: String, summaryId: String = TextTools.SUMMARY_CONFIGURED): TextTools.Result = refused()
    fun enhanceWith(text: String, systemPrompt: String, providerId: String, modelId: String): TextTools.Result = refused()
    fun summariseWith(text: String, systemPrompt: String, bullets: Boolean, providerId: String, modelId: String): TextTools.Result = refused()
    fun enhanceProviderLabel(): String? = null
    fun providerLabelFor(providerId: String): String? = null
    fun settingsSnapshot(): String? = null
    fun translateLanguages(): List<String> = emptyList()
    fun aiRoutingSnapshot(): String? = null
    fun clipboardLists(): String? = null
    fun importClipboardLists(json: String): TextTools.Result = refused()
    fun appendClipboardLists(json: String): TextTools.Result = refused()

    private fun refused() = TextTools.Result.failed(NOT_ON_WEB)

    companion object {
        const val NOT_ON_WEB = "not on web: the Text tools are held by Cloud Keyboard on the phone"
    }
}
