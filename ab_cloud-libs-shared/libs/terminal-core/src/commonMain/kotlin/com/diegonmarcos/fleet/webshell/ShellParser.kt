// #2490 the shell's grammar: words (quotes, escapes, $VAR, $(...)), lists (; && ||), pipes and redirects. Expansion happens at run time.
package com.diegonmarcos.fleet.webshell

class ShellSyntaxError(message: String) : Exception(message)

sealed class Part {
    class Text(val text: String, val quoted: Boolean) : Part()
    class Variable(val name: String, val quoted: Boolean) : Part()
    class Substitution(val line: String, val quoted: Boolean) : Part()
}

class Word(val parts: List<Part>)

/** [fd] 0, 1 or 2; [target] null for 2>&1. */
class Redirect(val fd: Int, val target: Word?, val append: Boolean)

class Command(val words: List<Word>, val redirects: List<Redirect>)

/** [join] is how this pipeline depends on the one before it: ";", "&&" or "||". */
class Pipeline(val join: String, val commands: List<Command>)

private class Token(val op: String?, val word: Word?)

private fun isNameChar(c: Char) = c.isLetterOrDigit() || c == '_'

private fun tokenize(line: String): List<Token> {
    val tokens = ArrayList<Token>()
    var parts = ArrayList<Part>()
    val text = StringBuilder()
    var inWord = false
    var i = 0

    fun flushText(quoted: Boolean) {
        if (text.isNotEmpty()) parts.add(Part.Text(text.toString(), quoted))
        text.clear()
    }
    fun endWord() {
        flushText(false)
        if (inWord) tokens.add(Token(null, Word(parts)))
        parts = ArrayList()
        inWord = false
    }
    fun op(o: String) {
        endWord()
        tokens.add(Token(o, null))
        i += o.length
    }
    // at a '$': a variable, a substitution, or the character itself
    fun dollar(quoted: Boolean) {
        val next = line.getOrNull(i + 1)
        when {
            next == '(' -> {
                var depth = 1
                var j = i + 2
                var quote: Char? = null
                while (j < line.length && depth > 0) {
                    val c = line[j]
                    if (quote != null) { if (c == quote) quote = null }
                    else if (c == '\'' || c == '"') quote = c
                    else if (c == '(') depth++
                    else if (c == ')') depth--
                    j++
                }
                if (depth > 0) throw ShellSyntaxError("unterminated \$(")
                flushText(quoted)
                parts.add(Part.Substitution(line.substring(i + 2, j - 1), quoted))
                i = j
            }
            next == '{' -> {
                val end = line.indexOf('}', i + 2)
                if (end < 0) throw ShellSyntaxError("unterminated \${")
                flushText(quoted)
                parts.add(Part.Variable(line.substring(i + 2, end), quoted))
                i = end + 1
            }
            next == '?' -> { flushText(quoted); parts.add(Part.Variable("?", quoted)); i += 2 }
            next != null && (next.isLetter() || next == '_') -> {
                var j = i + 1
                while (j < line.length && isNameChar(line[j])) j++
                flushText(quoted)
                parts.add(Part.Variable(line.substring(i + 1, j), quoted))
                i = j
            }
            else -> { text.append('$'); i++ }
        }
    }

    while (i < line.length) {
        val c = line[i]
        val next = line.getOrNull(i + 1)
        when {
            c == ' ' || c == '\t' -> { endWord(); i++ }
            c == '\n' || c == ';' -> { endWord(); tokens.add(Token(";", null)); i++ }
            c == '#' && !inWord -> while (i < line.length && line[i] != '\n') i++
            c == '|' -> op(if (next == '|') "||" else "|")
            c == '&' -> if (next == '&') op("&&") else throw ShellSyntaxError("background jobs are not available: one program runs at a time")
            c == '<' -> op("<")
            c == '>' -> op(if (next == '>') ">>" else ">")
            (c == '1' || c == '2') && next == '>' && !inWord ->
                op(if (line.startsWith("$c>&1", i)) "$c>&1" else if (line.startsWith("$c>>", i)) "$c>>" else "$c>")
            c == '\'' -> {
                val end = line.indexOf('\'', i + 1)
                if (end < 0) throw ShellSyntaxError("unterminated quote")
                flushText(false)
                parts.add(Part.Text(line.substring(i + 1, end), true))
                inWord = true
                i = end + 1
            }
            c == '"' -> {
                flushText(false)
                inWord = true
                i++
                val before = parts.size
                while (i < line.length && line[i] != '"') {
                    if (line[i] == '\\' && line.getOrNull(i + 1)?.let { it in "\"\\$`" } == true) { text.append(line[i + 1]); i += 2 }
                    else if (line[i] == '$') dollar(true)
                    else text.append(line[i++])
                }
                if (i >= line.length) throw ShellSyntaxError("unterminated quote")
                flushText(true)
                if (parts.size == before) parts.add(Part.Text("", true))
                i++
            }
            c == '\\' -> {
                flushText(false)
                if (next != null) parts.add(Part.Text(next.toString(), true))
                inWord = true
                i += 2
            }
            c == '$' -> { inWord = true; dollar(false) }
            else -> { text.append(c); inWord = true; i++ }
        }
    }
    endWord()
    return tokens
}

fun parseShellLine(line: String): List<Pipeline> {
    val pipelines = ArrayList<Pipeline>()
    var commands = ArrayList<Command>()
    var words = ArrayList<Word>()
    var redirects = ArrayList<Redirect>()
    var join = ";"
    var pending: String? = null   // a redirect waiting for its file

    fun endCommand(before: String) {
        if (pending != null || (words.isEmpty() && redirects.isEmpty())) throw ShellSyntaxError("syntax error near $before")
        commands.add(Command(words, redirects))
        words = ArrayList()
        redirects = ArrayList()
    }
    for (token in tokenize(line)) {
        val op = token.op
        when {
            op == null -> {
                val redirect = pending
                if (redirect == null) words.add(token.word!!)
                else redirects.add(Redirect(if (redirect == "<") 0 else if (redirect.startsWith("2")) 2 else 1, token.word, redirect.endsWith(">>")))
                pending = null
            }
            op.endsWith(">&1") -> redirects.add(Redirect(op.first().digitToInt(), null, false))
            op == "|" -> endCommand(op)
            op == "&&" || op == "||" || op == ";" -> {
                if (op == ";" && words.isEmpty() && redirects.isEmpty() && commands.isEmpty() && pending == null) continue
                endCommand(op)
                pipelines.add(Pipeline(join, commands))
                commands = ArrayList()
                join = op
            }
            else -> { if (pending != null) throw ShellSyntaxError("syntax error near $op"); pending = op }
        }
    }
    if (words.isNotEmpty() || redirects.isNotEmpty() || commands.isNotEmpty() || pending != null || join != ";") {
        endCommand("end of line")
        pipelines.add(Pipeline(join, commands))
    }
    return pipelines
}
