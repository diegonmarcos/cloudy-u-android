package com.diegonmarcos.clouddrive.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight

/**
 * #579 the fleet's StatusLight idiom, in Compose. This is the superapp's
 * `ui/StatusLight.kt` (#570/#573) reproduced state for state, because that file is
 * application code no library can export, and the IDIOM is what has to match: the
 * owner learns one green, one red and one honest grey once, and every card in
 * every fleet app keeps that promise.
 *
 * FOUR states, THREE appearances. [State.UNKNOWN] and [State.UNVERIFIABLE] draw
 * the same — same glyph, same colour — and differ only in the word: "nobody can
 * currently say" versus "nobody can ever say from here" (a preference this app
 * stored is what was ASKED FOR, not what is true). Colour is never the only
 * channel: every state carries a glyph whose SHAPE differs (filled disc, hollow
 * ring, question mark) and a word from the string table, so the light reads with
 * no colour at all. The colours are resources with the superapp's names and values
 * (colors.xml); test-drive-shell.sh compares them against the superapp's.
 * #2355 in commonMain: the words and colours come from the host's twins ([platformDriveLabels], [platformStatusColor]).
 */
object StatusLight {

    enum class State { ON, OFF, UNKNOWN, UNVERIFIABLE }

    /**
     * @param reading as every state source returns it. null is UNKNOWN and MUST NOT
     *   collapse to OFF: "would not say" and "said no" are different facts.
     * @param observed false ⇒ the reading came from a stored preference, not from
     *   the mechanism it describes, so it can support neither a green nor a red.
     */
    fun of(reading: Boolean?, observed: Boolean = true): State =
        if (!observed) State.UNVERIFIABLE
        else when (reading) {
            true -> State.ON
            false -> State.OFF
            null -> State.UNKNOWN
        }

    /** Shape first — this is what survives greyscale and colour blindness. */
    fun glyph(state: State): String = when (state) {
        State.ON -> "●"
        State.OFF -> "○"
        State.UNKNOWN -> "?"
        State.UNVERIFIABLE -> "?"
    }
}

/**
 * #608 the light in ONE character, for a DENSE row where the word would not fit: the glyph
 * in the state's colour, with the same word the card prints carried in the screen-reader
 * description — so the row is never colour-only, which is the rule [StatusLightRow] keeps
 * by printing the word outright.
 */
@Composable
fun StatusDot(state: StatusLight.State, rowLabel: String, modifier: Modifier = Modifier, glyph: String = StatusLight.glyph(state)) {
    val description = platformDriveLabels().describe(rowLabel, state)
    Text(
        glyph,
        modifier.testTag(DriveTags.STATUS_LIGHT).semantics { contentDescription = description },
        color = platformStatusColor(state),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

/** The light as a card prints it: glyph + word in the state's colour, described for TalkBack. */
@Composable
fun StatusLightRow(state: StatusLight.State, rowLabel: String, modifier: Modifier = Modifier) {
    val labels = platformDriveLabels()
    val colour = platformStatusColor(state)
    val description = labels.describe(rowLabel, state)
    Row(
        modifier.testTag(DriveTags.STATUS_LIGHT).semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            StatusLight.glyph(state) + " " + labels.word(state),
            color = colour,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
