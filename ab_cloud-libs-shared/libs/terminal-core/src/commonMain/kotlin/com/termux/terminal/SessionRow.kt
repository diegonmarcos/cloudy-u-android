package com.termux.terminal

/**
 * One row of the sessions drawer (#2490), for both APKs' lists and the web drawer: "[number] name", the title on its own line under a
 * name; struck through once the session ended, red when it failed.
 */
class SessionRow(number: Int, name: String?, title: String?, val running: Boolean, exitStatus: Int) {
    private val head = "[$number] " + name.orEmpty()
    val text: String = head + if (title.isNullOrEmpty()) "" else (if (name.isNullOrEmpty()) "" else "\n") + title
    /** How much of [text] is bold; the rest (the title) is italic. */
    val boldLength: Int = head.length
    val failed: Boolean = !running && exitStatus != 0
}
