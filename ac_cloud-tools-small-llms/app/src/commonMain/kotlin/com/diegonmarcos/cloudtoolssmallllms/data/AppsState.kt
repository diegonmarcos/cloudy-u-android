package com.diegonmarcos.cloudtoolssmallllms.data

/** One step of a running app: what it is, where it runs and how far it got. */
data class StepRun(val macro: String, val model: String?, val backend: String?, val status: String, val text: String?)

/** A run of an app: the steps as they progress and the final output. */
data class AppRun(val appId: String, val steps: List<StepRun>, val output: String?, val running: Boolean)

/** What the Apps page reads and does: the APK's ToolsModel, the browser's own state. */
interface AppsState {
    val models: ModelsData
    /** The Apps page's top filter (an id of tools-models.json::app_filters); the first is All. */
    var appFilter: String
    /** The app open in the Apps section; null = the icon grid. */
    var appId: String?
    val appRun: AppRun?
    fun closeApp()
    fun runApp(a: AppDef, input: String)
    /** Apps' Try in AI: open the AI section on the task of [model]'s macro. */
    fun tryInAi(model: String)
}
