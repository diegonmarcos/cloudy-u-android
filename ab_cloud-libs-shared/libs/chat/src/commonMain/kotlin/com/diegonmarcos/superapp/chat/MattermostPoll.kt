package com.diegonmarcos.superapp.chat

import com.diegonmarcos.superapp.chat.json.*
import kotlin.math.roundToInt

/**
 * #2087 A c3-bot poll: an ordinary post whose props carry `c3_poll` (contract v1) next to a standard interactive attachment with one
 * button per option (in option order; [actionIds]). Voting is the standard `POST /posts/{id}/actions/{action_id}` for the option's action.
 */
data class MattermostPoll(
    val pollId: String,
    val telegramPollId: String?,
    val question: String,
    val options: List<String>,
    val multiple: Boolean,
    val closed: Boolean,
    /** Option index to the usernames that voted for it. */
    val votes: Map<Int, List<String>>,
    /** The action id of each option's button (index = option), "" when the attachment lacks one. */
    val actionIds: List<String> = emptyList(),
)

/** #2087 Pure: the props parse, the tallies, the percentages and my vote. No Android, no network. */
object MattermostPolls {
    const val VERSION = 1

    /** The poll of a post's `props` object, or null when there is none, it is malformed or its `v` is unknown (the post then reads as plain text). */
    fun parse(props: JSONObject?): MattermostPoll? {
        if (props == null) return null
        val p = props.optJSONObject("c3_poll") ?: return null
        if (p.optInt("v", -1) != VERSION) return null
        val question = p.optString("question", "").takeIf { p.has("question") } ?: return null
        val arr = p.optJSONArray("options") ?: return null
        val options = (0 until arr.length()).map { arr.opt(it) as? String ?: return null }
        if (options.isEmpty()) return null
        val votes = mutableMapOf<Int, List<String>>()
        p.optJSONObject("votes")?.let { v ->
            for (k in v.keys()) {
                val i = k.toIntOrNull() ?: continue
                val list = v.optJSONArray(k) ?: continue
                if (i in options.indices) votes[i] = (0 until list.length()).mapNotNull { list.opt(it) as? String }
            }
        }
        val actions = props.optJSONArray("attachments")?.optJSONObject(0)?.optJSONArray("actions")
        val ids = actions?.let { a -> (0 until a.length()).map { a.optJSONObject(it)?.optString("id").orEmpty() } }.orEmpty()
        return MattermostPoll(
            pollId = p.optString("poll_id", ""),
            telegramPollId = if (p.isNull("telegram_poll_id")) null else p.optString("telegram_poll_id").ifEmpty { null },
            question = question, options = options, multiple = p.optBoolean("multiple", false), closed = p.optBoolean("closed", false),
            votes = votes, actionIds = ids,
        )
    }

    /** Votes per option, in option order. */
    fun tally(p: MattermostPoll): List<Int> = p.options.indices.map { p.votes[it]?.size ?: 0 }

    /** Distinct people who voted (a multiple-choice voter counts once). */
    fun totalVoters(p: MattermostPoll): Int = p.votes.values.flatten().toSet().size

    /** Whole percent of the voters that chose this option (0 when nobody voted). */
    fun percent(count: Int, total: Int): Int = if (total > 0) (count * 100.0 / total).roundToInt() else 0

    /** The bar's fill, 0..1: the option's votes against the leading option's (Telegram's bar). */
    fun barFraction(count: Int, counts: List<Int>): Float = counts.maxOrNull()?.takeIf { it > 0 }?.let { count.toFloat() / it } ?: 0f

    /** The option indexes this user voted for. */
    fun myChoices(p: MattermostPoll, username: String): List<Int> =
        if (username.isEmpty()) emptyList() else p.options.indices.filter { username in p.votes[it].orEmpty() }

    /** Results show once I voted or the poll is closed. */
    fun showResults(p: MattermostPoll, username: String): Boolean = p.closed || myChoices(p, username).isNotEmpty()

    /** The poll as it will read once the bridge records [choices] for [username] (shown at once; the server's edit then replaces it). */
    fun withMyVote(p: MattermostPoll, username: String, choices: List<Int>): MattermostPoll {
        val picked = if (p.multiple) choices else choices.takeLast(1)
        return p.copy(votes = p.options.indices.associateWith { i ->
            val others = p.votes[i].orEmpty().filter { it != username }
            if (i in picked) others + username else others
        })
    }

    /**
     * The options to press so that [username]'s votes become [desired] (the bridge toggles: a press on an option I hold retracts it).
     * Single choice: pressing another option moves the vote, pressing my own retracts it, so a retract is one press on my option.
     * Multiple: one press per changed option.
     */
    fun votePresses(p: MattermostPoll, username: String, desired: List<Int>): List<Int> {
        val now = myChoices(p, username)
        return if (p.multiple) ((now - desired.toSet()) + (desired - now.toSet())).sorted()
        else if (desired.isEmpty()) now else desired.takeLast(1).filter { it !in now }
    }
}
