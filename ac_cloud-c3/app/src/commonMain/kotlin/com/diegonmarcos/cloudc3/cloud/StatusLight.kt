package com.diegonmarcos.cloudc3.cloud

/**
 * The one place a reading about whether something is WORKING becomes something on screen —
 * MOVED from the SuperApp's ui package with the container sheet that resolves through it
 * (#648), body unchanged; same colour names, same values (colors.xml), same four words.
 *
 * FOUR states, because reality has four: red and green are two, the third is NOT YET
 * KNOWN, the fourth is NOT KNOWABLE — a preference is what was ASKED FOR, never what is
 * true. [UNKNOWN] and [UNVERIFIABLE] draw the same because to the owner they are the same
 * fact: nobody can currently say. Colour is never the only channel: every state carries a
 * glyph whose SHAPE differs, and a word from the string table (StatusLightAndroid, the Android half: #2207 keeps this file wasm-pure).
 */
object StatusLight {

    enum class State { ON, OFF, UNKNOWN, UNVERIFIABLE }

    /**
     * A reading, and whether it was a look at the thing itself.
     *
     * @param reading null is UNKNOWN and MUST NOT collapse to OFF: "the platform would not
     *   say" and "the platform said no" are different facts, and a light that merges them
     *   is the lie this type exists to prevent.
     * @param observed false ⇒ [reading] came from a preference this app stored, not from
     *   the mechanism it describes, so it cannot support a green OR a red.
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
        State.ON -> "●"             // ● filled
        State.OFF -> "○"            // ○ hollow
        State.UNKNOWN -> "?"
        State.UNVERIFIABLE -> "?"   // same appearance, different word
    }
}
