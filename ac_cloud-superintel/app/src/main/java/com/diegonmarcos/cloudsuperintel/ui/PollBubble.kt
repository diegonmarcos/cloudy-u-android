package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.chat.MattermostPoll
import com.diegonmarcos.superapp.chat.MattermostPolls
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.topics_poll
import com.diegonmarcos.cloudsuperintel.res.topics_poll_multiple
import com.diegonmarcos.cloudsuperintel.res.topics_poll_no_votes
import com.diegonmarcos.cloudsuperintel.res.topics_poll_vote
import com.diegonmarcos.cloudsuperintel.res.topics_poll_votes
import org.jetbrains.compose.resources.pluralStringResource

/** Test tags of the poll bubble (Robolectric/Compose tests read them). */
object PollTags {
    fun poll(id: String) = "topics_poll_$id"
    fun option(id: String, i: Int) = "topics_poll_${id}_option_$i"
    fun percent(id: String, i: Int) = "topics_poll_${id}_percent_$i"
    fun bar(id: String, i: Int) = "topics_poll_${id}_bar_$i"
    fun check(id: String, i: Int) = "topics_poll_${id}_check_$i"
    fun radio(id: String, i: Int) = "topics_poll_${id}_radio_$i"
    fun vote(id: String) = "topics_poll_${id}_vote"
    fun total(id: String) = "topics_poll_${id}_total"
}

/**
 * #2087 A c3-bot poll as Telegram draws it: the question in bold, a "Poll" / "Multiple-choice poll" caption, one row per option and
 * "N votes" at the bottom. Before I vote each row is a radio circle (a checkbox when multiple) and the option; after I vote, or when the
 * poll is closed, it is the percentage, the option, a bar proportional to its votes and a check mark on my choice. Stateless over [poll]:
 * a tap on a single-choice option calls [onVote] at once (my own option again retracts, with an empty list); for a multiple-choice poll the ticks are local until the Vote button.
 */
@Composable
fun PollBody(postId: String, poll: MattermostPoll, me: String, onVote: (List<Int>) -> Unit, modifier: Modifier = Modifier) {
    val counts = MattermostPolls.tally(poll)
    val total = MattermostPolls.totalVoters(poll)
    val results = MattermostPolls.showResults(poll, me)
    val mine = MattermostPolls.myChoices(poll, me)
    var ticked by remember(postId, mine) { mutableStateOf(mine) }
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.testTag(PollTags.poll(postId))) {
        Text(poll.question, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(stringResource(if (poll.multiple) Res.string.topics_poll_multiple else Res.string.topics_poll), color = muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        poll.options.forEachIndexed { i, option ->
            Row(
                Modifier.fillMaxWidth().then(if (poll.closed) Modifier else Modifier.clickable {
                    if (poll.multiple) { ticked = if (i in ticked) ticked - i else ticked + i } else { onVote(if (i in mine) emptyList() else listOf(i)) }   // the bridge toggles: my own option again retracts
                }).padding(vertical = 6.dp).testTag(PollTags.option(postId, i)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                    if (results) Text(MattermostPolls.percent(counts[i], total).toString() + "%", Modifier.testTag(PollTags.percent(postId, i)), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    else {
                        val shape = if (poll.multiple) RoundedCornerShape(4.dp) else CircleShape
                        Box(Modifier.size(20.dp).clip(shape).border(2.dp, accent, shape).testTag(PollTags.radio(postId, i)), contentAlignment = Alignment.Center) {
                            if (i in ticked) Box(Modifier.size(10.dp).clip(if (poll.multiple) RoundedCornerShape(2.dp) else CircleShape).background(accent))
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(option, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
                    if (results) Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(muted.copy(alpha = 0.18f))) {
                        Box(Modifier.fillMaxWidth(MattermostPolls.barFraction(counts[i], counts)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(accent).testTag(PollTags.bar(postId, i)))
                    }
                }
                Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                    if (results && i in (if (poll.multiple) ticked else mine)) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp).testTag(PollTags.check(postId, i)), tint = accent)
                }
            }
        }
        if (poll.multiple && !poll.closed && ticked.sorted() != mine) {
            val on = ticked.isNotEmpty() || mine.isNotEmpty()
            Box(
                Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (on) accent else accent.copy(alpha = 0.3f))
                    .then(if (on) Modifier.clickable { onVote(ticked.sorted()) } else Modifier).padding(vertical = 8.dp).testTag(PollTags.vote(postId)),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(Res.string.topics_poll_vote), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Medium) }
        }
        Text(
            if (total == 0) stringResource(Res.string.topics_poll_no_votes) else pluralStringResource(Res.plurals.topics_poll_votes, total, total),
            Modifier.padding(top = 6.dp).testTag(PollTags.total(postId)), color = muted, fontSize = 12.sp,
        )
    }
}
