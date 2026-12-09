package app.sterna.core.data.db

/**
 * #2064 step 1: what the open of `sterna.db` does with the file it finds, decided BEFORE Room touches it.
 *
 * The database holds rows that cannot be fetched again (`outbox`, `local_drafts`, `snoozed`, `scheduled_sends`,
 * `purge_snapshot`), so no path ends in a silent wipe:
 * - [CREATE]: no file (or version 0): Room creates it.
 * - [OPEN]: the file is at the head version.
 * - [MIGRATE]: a chain of registered steps leads from the file's version to the head.
 * - [SALVAGE]: no chain exists (a hole in the ladder, a version older than the ladder, a downgrade from a newer
 *   build) or the file is damaged: the intent rows are exported and the file is set aside ([IntentSalvage]),
 *   then a fresh database is created and the rows are imported back.
 */
enum class DbOpenPlan { CREATE, OPEN, MIGRATE, SALVAGE }

object DbOpenPlanner {
    /**
     * [fileVersion] is the file's `user_version`, null when there is no file, [corrupt] when it could not be read
     * as a database at all. [steps] are the registered migrations as (start, end).
     */
    fun plan(fileVersion: Int?, head: Int, steps: List<Pair<Int, Int>>, corrupt: Boolean = false): DbOpenPlan = when {
        corrupt -> DbOpenPlan.SALVAGE
        fileVersion == null || fileVersion == 0 -> DbOpenPlan.CREATE
        fileVersion == head -> DbOpenPlan.OPEN
        fileVersion > head -> DbOpenPlan.SALVAGE
        reachable(fileVersion, head, steps) -> DbOpenPlan.MIGRATE
        else -> DbOpenPlan.SALVAGE
    }

    /** Whether upward steps chain from [from] to exactly [head] (Room never steps past the head). */
    fun reachable(from: Int, head: Int, steps: List<Pair<Int, Int>>): Boolean {
        val seen = HashSet<Int>()
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val v = queue.removeFirst()
            if (v == head) return true
            if (!seen.add(v)) continue
            steps.filter { it.first == v && it.second > v && it.second <= head }.forEach { queue.addLast(it.second) }
        }
        return false
    }
}
