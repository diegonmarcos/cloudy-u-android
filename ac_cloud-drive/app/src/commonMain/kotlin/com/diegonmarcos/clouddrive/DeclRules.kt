package com.diegonmarcos.clouddrive

/** The two rules a declared value must pass, shared by the parsers and the engines that run the value. */
object DeclRules {
    private val SEGMENT = Regex("[A-Za-z0-9._-]+")

    /** The declared bare root must be a plain relative folder. */
    fun validRoot(root: String): Boolean = root.isNotBlank() && !root.startsWith("/") && root.split('/').all { SEGMENT.matches(it) && it != ".." && it != "." }

    /** A glob a `find -name` accepts: letters, digits, `. _ - * ?` only (never a quote, a slash or a space). */
    fun safeGlob(g: String): Boolean = g.isNotBlank() && g.length <= 64 && g.all { it.isLetterOrDigit() || it in "._-*?" } && g != "*" && g != ".*"
}
