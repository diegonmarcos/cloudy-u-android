package com.diegonmarcos.fleet.webshell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A filesystem in a map and the few applets the tests need. */
private class FakeHost : ShellHost {
    val directories = mutableSetOf("/", "/home", "/home/web", "/tmp")
    val files = mutableMapOf<String, ByteArray>()
    override val applets = setOf("echo", "cat", "wc", "false", "true")

    override fun run(argv: List<String>, env: Map<String, String>, cwd: String, stdin: ByteArray, tty: Boolean): AppletResult {
        fun done(status: Int, out: String = "", err: String = "") = AppletResult(status, out.encodeToByteArray(), err.encodeToByteArray())
        val args = argv.drop(1)
        return when (argv[0]) {
            "echo" -> done(0, args.joinToString(" ") + "\n")
            "cat" -> if (args.isEmpty()) AppletResult(0, stdin, ByteArray(0)) else {
                val found = files[resolvePath(cwd, args[0])]
                if (found == null) done(1, err = "cat: ${args[0]}: No such file or directory\n") else AppletResult(0, found, ByteArray(0))
            }
            "wc" -> done(0, "${stdin.decodeToString().split(Regex("\\s+")).count { it.isNotEmpty() }}\n")
            "false" -> done(1)
            else -> done(0)
        }
    }

    override fun isDirectory(path: String) = path in directories
    override fun list(path: String) =
        (directories + files.keys).filter { it != "/" && it.substringBeforeLast('/').ifEmpty { "/" } == path }.map { it.substringAfterLast('/') }
    override fun read(path: String) = files[path]
    override fun write(path: String, data: ByteArray, append: Boolean): Boolean {
        if (path in directories || path.substringBeforeLast('/').ifEmpty { "/" } !in directories) return false
        files[path] = if (append) (files[path] ?: ByteArray(0)) + data else data
        return true
    }
}

class ShellTest {
    private val host = FakeHost()
    private val shell = Shell(host, mapOf("nix" to "nix: needs the phone"))

    private fun run(line: String): String {
        val out = StringBuilder()
        shell.execute(line) { out.append(it.decodeToString()) }
        return out.toString()
    }

    @Test fun echoAndPipe() {
        assertEquals("a b\n", run("echo a b"))
        assertEquals("2\n", run("echo a b | wc -w"))
    }

    @Test fun quotingAndVariables() {
        assertEquals("a  b \$x\n", run("echo 'a  b' \\\$x"))
        assertEquals("1 2|1 2\n", run("x='1 2'; echo \"\$x|\${x}\""))
        assertEquals("[hi]\n", run("export g=hi && echo [\$(echo \$g)]"))
        assertEquals("y=1 z\n", run("echo y=1 z # comment"))
    }

    @Test fun cdAndPwd() {
        assertEquals("/tmp\n", run("cd /tmp && pwd"))
        assertEquals("/home/web\n", run("cd -"))
        assertEquals("sh: cd: nope: No such directory\n", run("cd nope"))
        assertEquals("/\n", run("cd ../..; pwd"))
    }

    @Test fun exitCodes() {
        assertEquals("1\n", run("false; echo \$?"))
        assertEquals("no\n", run("false && echo yes || echo no"))
        assertEquals("sh: nope: not found\n127\n", run("nope; echo \$?"))
        assertEquals("nix: needs the phone\n", run("nix build"))
        run("exit 3")
        assertTrue(shell.exited)
        assertEquals(3, shell.status)
    }

    @Test fun redirectsAndGlobs() {
        assertEquals("", run("echo one > f.txt; echo two >> f.txt"))
        assertEquals("one\ntwo\n", run("cat < f.txt"))
        assertEquals("f.txt *.no *.txt\n", run("echo *.txt *.no '*.txt'"))
        assertEquals("", run("cat missing 2> err"))
        assertEquals("cat: missing: No such file or directory\n", run("cat err"))
        assertEquals("", run("cat missing > /dev/null 2>&1"))
    }

    @Test fun syntaxErrors() {
        assertEquals("sh: unterminated quote\n", run("echo 'x"))
        assertEquals("sh: syntax error near |\n", run("| wc"))
        assertEquals(2, shell.status)
    }

    @Test fun sessionEditsTheLineAndRunsIt() {
        val screen = StringBuilder()
        val session = ShellSession(shell, { screen.append(it) }, { 80 })
        session.start()
        session.input("echo abx\u007fc")
        session.input("\u001b[D\u001b[DZ\r")
        assertTrue("aZbc\r\n" in screen.toString())
        screen.clear()
        session.input("\u001b[A\r")
        assertTrue("aZbc\r\n" in screen.toString())
        session.input("\u0004")
        assertTrue(!session.running)
    }
}
