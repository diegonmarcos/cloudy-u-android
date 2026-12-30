// #2490 what the shell asks of its host: a filesystem and a way to run one applet to the end. The browser answers with its in-page
// filesystem and a fresh WASI instance of busybox per command (terminal-pages); tests answer with a fake.
package com.diegonmarcos.fleet.webshell

class AppletResult(val status: Int, val out: ByteArray, val err: ByteArray)

interface ShellHost {
    /** The names [run] takes. */
    val applets: Set<String>
    /** [tty]: stdout is the terminal itself (ls then draws its columns). */
    fun run(argv: List<String>, env: Map<String, String>, cwd: String, stdin: ByteArray, tty: Boolean): AppletResult
    fun isDirectory(path: String): Boolean
    /** Names in a directory, without "." and ".."; empty when it is none. */
    fun list(path: String): List<String>
    fun read(path: String): ByteArray?
    /** False when the path cannot be written (no parent directory, or it is a directory). */
    fun write(path: String, data: ByteArray, append: Boolean): Boolean
}

/** [path] against [cwd], with "." and ".." resolved. */
fun resolvePath(cwd: String, path: String): String {
    val parts = ArrayList<String>()
    for (p in (if (path.startsWith("/")) path else "$cwd/$path").split('/')) {
        when (p) {
            "", "." -> {}
            ".." -> parts.removeLastOrNull()
            else -> parts.add(p)
        }
    }
    return "/" + parts.joinToString("/")
}
