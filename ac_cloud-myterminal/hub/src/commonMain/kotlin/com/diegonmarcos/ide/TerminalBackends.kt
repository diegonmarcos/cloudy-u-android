package com.diegonmarcos.ide

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** An SSH target descriptor from terminal-targets.json::backends. */
data class TerminalTarget(
    val key:   String,
    val label: String,
    val host:  String,
    val port:  Int,
    val user:  String,
    /** The one command that installs sshd in this env — declared, because
     *  the setup instructions are generated per backend rather than
     *  hand-written once for two envs that do not share a package manager. */
    val sshdInstall: String = "",
    /** The terminal app's package: what MyTerminal binds its session service in, and
     *  detects as installed. Declared, never a literal in Kotlin. */
    val pkg: String = "",
)

/**
 * EVERY declared backend of `data/terminal-targets.json`, in the order it declares them: the
 * APK parses the copy baked into BuildConfig, the web page the document of the same file.
 */
fun terminalBackends(json: String): List<TerminalTarget> =
    Json.parseToJsonElement(json).jsonObject.getValue("backends").jsonObject.map { (key, value) ->
        val obj = value as JsonObject
        fun text(name: String) = obj.getValue(name).jsonPrimitive.content
        TerminalTarget(
            key         = key,
            label       = text("label"),
            host        = text("host"),
            port        = obj.getValue("port").jsonPrimitive.int,
            user        = text("user"),
            sshdInstall = obj["sshd_install"]?.jsonPrimitive?.content.orEmpty(),
            pkg         = obj["package"]?.jsonPrimitive?.content.orEmpty(),
        )
    }
