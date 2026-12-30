// #2490 the shell's host in the browser: webshell.js holds the files and runs busybox.wasm; bytes cross as latin1 strings.
package com.diegonmarcos.fleet.terminalpages

import com.diegonmarcos.fleet.webshell.AppletResult
import com.diegonmarcos.fleet.webshell.ShellHost

@JsFun("(cb) => window.fleetShell.ready.then(() => cb())")
internal external fun jsShellReady(then: () -> Unit)

@JsFun("() => window.fleetShell.loaded()")
private external fun jsLoaded(): Boolean

@JsFun("(a, e, c, i, t) => window.fleetShell.run(a, e, c, i, t)")
private external fun jsRun(argv: String, env: String, cwd: String, stdin: String, tty: Boolean): Int

@JsFun("() => window.fleetShell.out()")
private external fun jsOut(): String

@JsFun("() => window.fleetShell.err()")
private external fun jsErr(): String

@JsFun("(p) => window.fleetShell.isDir(p)")
private external fun jsIsDir(path: String): Boolean

@JsFun("(p) => window.fleetShell.list(p)")
private external fun jsList(path: String): String

@JsFun("(p) => window.fleetShell.read(p)")
private external fun jsRead(path: String): String?

@JsFun("(p, d, a) => window.fleetShell.write(p, d, a)")
private external fun jsWrite(path: String, data: String, append: Boolean): Boolean

@JsFun("(bold) => window.fleetShell.font(bold)")
private external fun jsFont(bold: Boolean): String

private fun latin(bytes: ByteArray) = CharArray(bytes.size) { (bytes[it].toInt() and 255).toChar() }.concatToString()
private fun unlatin(text: String) = ByteArray(text.length) { text[it].code.toByte() }

internal fun webFont(bold: Boolean): ByteArray = unlatin(jsFont(bold))

/** busybox's applets as terminal-pages/busybox/busybox.json builds them (the generated file names them). */
internal object WebShellHost : ShellHost {
    override val applets: Set<String> get() = if (jsLoaded()) webApplets else emptySet()

    override fun run(argv: List<String>, env: Map<String, String>, cwd: String, stdin: ByteArray, tty: Boolean): AppletResult {
        val status = jsRun(argv.joinToString("\u0000"), env.entries.joinToString("\u0000") { "${it.key}=${it.value}" }, cwd, latin(stdin), tty)
        return AppletResult(status, unlatin(jsOut()), unlatin(jsErr()))
    }

    override fun isDirectory(path: String) = jsIsDir(path)
    override fun list(path: String) = jsList(path).let { if (it.isEmpty()) emptyList() else it.split('\u0000') }
    override fun read(path: String) = jsRead(path)?.let(::unlatin)
    override fun write(path: String, data: ByteArray, append: Boolean) = jsWrite(path, latin(data), append)
}
