// #2490 the web terminals' shell. WASI has no fork or exec, so this is the shell: it expands words, runs builtins itself and each applet
// through [ShellHost.run] to its end; a pipe hands one command's whole output to the next.
package com.diegonmarcos.fleet.webshell

/** [unavailable] maps a command name to what it answers instead (a program that needs the phone). */
class Shell(
    private val host: ShellHost,
    private val unavailable: Map<String, String> = emptyMap(),
    val env: MutableMap<String, String> = mutableMapOf("HOME" to "/home/web", "PATH" to "/bin", "TERM" to "xterm-256color", "USER" to "web"),
) {
    var cwd: String = env["HOME"].orEmpty().ifEmpty { "/" }.let { if (host.isDirectory(it)) it else "/" }
        private set
    var status: Int = 0
        private set
    /** Set by `exit`. */
    var exited: Boolean = false
        private set

    val builtins = listOf("cd", "exit", "export", "help", "pwd", "type", "unset")

    fun commandNames(): List<String> = (builtins + host.applets + unavailable.keys).distinct().sorted()

    /** The paths that begin with [word], directories ending in "/", files in " ". */
    fun fileCompletions(word: String): List<String> {
        val directory = word.substringBeforeLast('/', "").let { if ('/' in word) "$it/" else "" }
        val prefix = word.removePrefix(directory)
        val at = if (directory.startsWith("~/")) env["HOME"].orEmpty() + directory.drop(1) else directory
        val path = resolvePath(cwd, at.ifEmpty { "." })
        return host.list(path).filter { it.startsWith(prefix) && (prefix.startsWith(".") || !it.startsWith(".")) }.sorted()
            .map { directory + it + if (host.isDirectory(resolvePath(path, it))) "/" else " " }
    }

    /** Runs a line; what the programs print reaches [output] in order. */
    fun execute(line: String, output: (ByteArray) -> Unit) {
        try {
            run(parseShellLine(line), output, output)
        } catch (e: ShellSyntaxError) {
            status = 2
            output("sh: ${e.message}\n".encodeToByteArray())
        }
    }

    private var terminal = true   // false inside $(...)

    private fun run(pipelines: List<Pipeline>, out: (ByteArray) -> Unit, err: (ByteArray) -> Unit) {
        for (pipeline in pipelines) {
            if (exited) return
            if (pipeline.join == "&&" && status != 0 || pipeline.join == "||" && status == 0) continue
            var input = ByteArray(0)
            pipeline.commands.forEachIndexed { index, command ->
                val piped = Buffer()
                val last = index == pipeline.commands.lastIndex
                runCommand(command, input, if (last) out else piped::add, err, inPipe = pipeline.commands.size > 1, last)
                input = piped.bytes()
            }
        }
    }

    private class Buffer {
        private val chunks = ArrayList<ByteArray>()
        fun add(chunk: ByteArray) { chunks.add(chunk) }
        fun bytes(): ByteArray {
            val all = ByteArray(chunks.sumOf { it.size })
            var at = 0
            for (c in chunks) { c.copyInto(all, at); at += c.size }
            return all
        }
    }

    private fun runCommand(command: Command, stdin: ByteArray, pipeOut: (ByteArray) -> Unit, terminalErr: (ByteArray) -> Unit, inPipe: Boolean, last: Boolean) {
        var input = stdin
        var out = pipeOut
        var err = terminalErr
        var tty = terminal
        val assignments = ArrayList<Pair<String, String>>()
        val argv = ArrayList<String>()
        for (word in command.words) {
            val assignment = if (argv.isEmpty()) assignmentOf(word, terminalErr) else null
            if (assignment != null) assignments.add(assignment) else argv.addAll(expand(word, terminalErr))
        }
        for (redirect in command.redirects) {
            val target = redirect.target
            if (target == null) {
                if (redirect.fd == 2) err = out else out = err
                continue
            }
            val name = expand(target, terminalErr).singleOrNull()
            val path = name?.let { resolvePath(cwd, it) }
            if (redirect.fd == 0) {
                input = path?.let { host.read(it) } ?: return fail(terminalErr, "sh: ${name ?: "ambiguous redirect"}: No such file or directory", 1)
                continue
            }
            if (path == null || path != "/dev/null" && !host.write(path, ByteArray(0), redirect.append)) {
                return fail(terminalErr, "sh: ${name ?: "ambiguous redirect"}: cannot write", 1)
            }
            val sink: (ByteArray) -> Unit = { if (path != "/dev/null") host.write(path, it, true) }
            if (redirect.fd == 2) err = sink else { out = sink; tty = false }
        }
        if (argv.isEmpty()) {
            assignments.forEach { env[it.first] = it.second }
            status = 0
            return
        }
        val name = argv[0].removePrefix("/bin/")
        val refusal = unavailable[name]
        status = when {
            refusal != null -> { err("$refusal\n".encodeToByteArray()); 127 }
            name in builtins -> builtin(argv, out, err, inPipe)
            name in host.applets -> {
                val result = host.run(listOf(name) + argv.drop(1), env + assignments + ("PWD" to cwd), cwd, input, tty && last)
                if (result.out.isNotEmpty()) out(result.out)
                if (result.err.isNotEmpty()) err(result.err)
                result.status
            }
            else -> { err("sh: $name: not found\n".encodeToByteArray()); 127 }
        }
    }

    private fun fail(err: (ByteArray) -> Unit, message: String, code: Int) {
        err("$message\n".encodeToByteArray())
        status = code
    }

    // as in a subshell, cd, export, unset and exit change nothing from inside a pipe
    private fun builtin(argv: List<String>, out: (ByteArray) -> Unit, err: (ByteArray) -> Unit, inPipe: Boolean): Int {
        fun say(s: String) = out("$s\n".encodeToByteArray())
        fun complain(s: String) = err("sh: $s\n".encodeToByteArray())
        val args = argv.drop(1)
        when (argv[0].removePrefix("/bin/")) {
            "pwd" -> say(cwd)
            "cd" -> {
                val wanted = args.firstOrNull() ?: env["HOME"] ?: "/"
                val back = wanted == "-"
                val path = resolvePath(cwd, if (back) env["OLDPWD"] ?: cwd else wanted)
                if (!host.isDirectory(path)) { complain("cd: $wanted: No such directory"); return 1 }
                if (back) say(path)
                if (!inPipe) { env["OLDPWD"] = cwd; cwd = path }
            }
            "export" -> {
                if (args.isEmpty()) env.entries.sortedBy { it.key }.forEach { say("export ${it.key}='${it.value}'") }
                else if (!inPipe) args.forEach { if ('=' in it) env[it.substringBefore('=')] = it.substringAfter('=') }
            }
            "unset" -> if (!inPipe) args.forEach { env.remove(it) }
            "exit" -> {
                val code = args.firstOrNull()?.toIntOrNull() ?: status
                if (!inPipe) exited = true
                return code and 255
            }
            "type" -> {
                var missing = 0
                for (a in args) {
                    when (a) {
                        in builtins -> say("$a is a shell builtin")
                        in host.applets -> say("$a is /bin/$a")
                        else -> { complain("type: $a: not found"); missing = 1 }
                    }
                }
                return missing
            }
            "help" -> say(commandNames().joinToString(" "))
        }
        return 0
    }

    private fun assignmentOf(word: Word, err: (ByteArray) -> Unit): Pair<String, String>? {
        val first = word.parts.firstOrNull() as? Part.Text ?: return null
        if (first.quoted) return null
        val name = first.text.substringBefore('=', "")
        if (name.isEmpty() || name.first().isDigit() || !name.all { it.isLetterOrDigit() || it == '_' }) return null
        val rest = listOf(Part.Text(first.text.substringAfter('='), false)) + word.parts.drop(1)
        return name to rest.joinToString("") { value(it, err) }.let { if (it.startsWith("~")) env["HOME"].orEmpty() + it.drop(1) else it }
    }

    private fun value(part: Part, err: (ByteArray) -> Unit): String = when (part) {
        is Part.Text -> part.text
        is Part.Variable -> if (part.name == "?") status.toString() else env[part.name].orEmpty()
        is Part.Substitution -> {
            val captured = Buffer()
            val sub = Shell(host, unavailable, LinkedHashMap(env))
            sub.terminal = false
            sub.cwd = cwd
            sub.status = status
            try {
                sub.run(parseShellLine(part.line), captured::add, err)
            } catch (e: ShellSyntaxError) {
                err("sh: ${e.message}\n".encodeToByteArray())
            }
            status = sub.status
            captured.bytes().decodeToString().trimEnd('\n')
        }
    }

    /** One word to its arguments: unquoted expansions split on blanks, unquoted * ? [ match file names. */
    private fun expand(word: Word, err: (ByteArray) -> Unit): List<String> {
        val fields = ArrayList<List<Pair<Char, Boolean>>>()
        var field = ArrayList<Pair<Char, Boolean>>()
        var started = false
        word.parts.forEachIndexed { index, part ->
            var text = value(part, err)
            val quoted = when (part) {
                is Part.Text -> part.quoted
                is Part.Variable -> part.quoted
                is Part.Substitution -> part.quoted
            }
            if (index == 0 && part is Part.Text && !quoted && (text == "~" || text.startsWith("~/"))) text = env["HOME"].orEmpty() + text.drop(1)
            if (!quoted && part !is Part.Text) {
                for (c in text) {
                    if (c.isWhitespace()) {
                        if (started) fields.add(field)
                        field = ArrayList()
                        started = false
                    } else {
                        field.add(c to false)
                        started = true
                    }
                }
            } else {
                text.forEach { field.add(it to quoted) }
                started = true
            }
        }
        if (started) fields.add(field)
        return fields.flatMap { glob(it) }
    }

    private fun glob(field: List<Pair<Char, Boolean>>): List<String> {
        val literal = field.map { it.first }.joinToString("")
        if (field.none { !it.second && it.first in "*?[" }) return listOf(literal)
        // the path one segment at a time; a quoted wildcard is escaped
        val segments = ArrayList<List<Pair<Char, Boolean>>>()
        var segment = ArrayList<Pair<Char, Boolean>>()
        for (c in field) if (c.first == '/') { segments.add(segment); segment = ArrayList() } else segment.add(c)
        segments.add(segment)
        var matches = listOf(if (literal.startsWith("/")) "/" else "")
        for ((index, s) in segments.withIndex()) {
            if (s.isEmpty()) continue
            val last = index == segments.lastIndex
            val wild = s.any { !it.second && it.first in "*?[" }
            matches = matches.flatMap { prefix ->
                val directory = resolvePath(cwd, prefix.ifEmpty { "." })
                val names = if (!wild) {
                    listOf(s.map { it.first }.joinToString("")).filter { it == "." || it == ".." || it in host.list(directory) }
                } else {
                    val pattern = globRegex(s)
                    host.list(directory).filter { pattern.matches(it) && (s.first().first == '.' || !it.startsWith(".")) }.sorted()
                }
                names.map { prefix + it }.filter { last || host.isDirectory(resolvePath(cwd, it)) }.map { if (last) it else "$it/" }
            }
        }
        return matches.ifEmpty { listOf(literal) }
    }

    private fun globRegex(segment: List<Pair<Char, Boolean>>): Regex {
        val pattern = StringBuilder()
        var i = 0
        while (i < segment.size) {
            val (c, quoted) = segment[i]
            val close = if (!quoted && c == '[') (i + 2 until segment.size).firstOrNull { segment[it].first == ']' } else null
            when {
                !quoted && c == '*' -> pattern.append(".*")
                !quoted && c == '?' -> pattern.append('.')
                close != null -> {
                    var set = segment.subList(i + 1, close).map { it.first }.joinToString("")
                    val negate = set.startsWith("!") || set.startsWith("^")
                    if (negate) set = set.drop(1)
                    pattern.append('[').append(if (negate) "^" else "").append(set.replace("\\", "\\\\").replace("[", "\\[")).append(']')
                    i = close
                }
                else -> pattern.append(Regex.escape(c.toString()))
            }
            i++
        }
        return Regex(pattern.toString())
    }
}
