package com.diegonmarcos.cloudlib.gitsync

/** #2490 the files the git client reaches: an ssh key and its known_hosts, in the caller's private storage. */
interface GitDisk {
    /** The file's text, or null when there is no such file. */
    fun readText(path: String): String?
    /** Writes [text], creating the directories above [path]. */
    fun writeText(path: String, text: String)
}

/** #2490 the one file [RepoRegistry] persists. */
interface TextStore {
    /** Null when nothing was ever written. */
    fun read(): String?
    /** Replaces the whole content; a crash mid-write must not leave half of it. */
    fun write(text: String)
}

/** [path] as an absolute one, without a trailing separator: what a repository's id is made from. */
internal expect fun repoPathKey(path: String): String
