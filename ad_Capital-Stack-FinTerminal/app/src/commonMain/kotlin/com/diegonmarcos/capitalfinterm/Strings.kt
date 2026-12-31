package com.diegonmarcos.capitalfinterm

/** A res/values string with its `%1$s` slots filled, the one form this app's strings use (common code has no String.format). */
fun filled(template: String, vararg args: String): String = args.foldIndexed(template) { i, s, arg -> s.replace("%${i + 1}\$s", arg) }
