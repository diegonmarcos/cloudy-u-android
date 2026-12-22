package com.diegonmarcos.fleet.platform

/**
 * #2216 S4 what a screen asks the platform to do for it. Android: Intents (ACTION_VIEW, the share sheet, the clipboard, the fleet app's launch intent).
 * Browser: a new tab, the Web Share API (the clipboard when the browser has none), the async clipboard, and the WebApps URL of the other fleet app.
 */
sealed class ActionResult {
    object Done : ActionResult()
    data class Unavailable(val reason: String) : ActionResult()
}

interface PlatformActions {
    fun openUrl(url: String): ActionResult
    fun share(text: String, title: String? = null): ActionResult
    fun copy(label: String, text: String): ActionResult

    /** Opens another fleet app by its build.json::name (e.g. "cloud-account"), at [route] when the app understands one. */
    fun openFleetApp(app: String, route: String? = null): ActionResult
}

/** Records every action and does nothing: the fixture platform's, so both parity sides see the same (empty) world. */
class RecordingActions : PlatformActions {
    val log = mutableListOf<String>()
    override fun openUrl(url: String): ActionResult { log += "open $url"; return ActionResult.Done }
    override fun share(text: String, title: String?): ActionResult { log += "share ${title.orEmpty()}|$text"; return ActionResult.Done }
    override fun copy(label: String, text: String): ActionResult { log += "copy $label|$text"; return ActionResult.Done }
    override fun openFleetApp(app: String, route: String?): ActionResult { log += "app $app ${route.orEmpty()}".trim(); return ActionResult.Done }
}
