package com.diegonmarcos.cloudlib.gitsync

internal actual fun repoPathKey(path: String): String = path.replace(Regex("/+"), "/").trimEnd('/')
