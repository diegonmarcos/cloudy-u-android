package com.diegonmarcos.clouddrive.runtime

/**
 * #2490 the pages ("section/page", page empty for a section with none) the web page draws from shared code. Every other page of build.json::ui
 * needs the phone and is named, with its reason, in build.json::web.unavailable; WebCoverageTest holds the two to the whole of ui.sections.
 */
object WebCoverage {
    val drawn: Set<String> = setOf(
        "projects/", "ai/", "git/me", "git/cloud", "mounts/rclone", "explorer/cloud",
        "configs/mounts", "configs/fsync", "configs/general", "configs/perms", "configs/about",
    )
}
