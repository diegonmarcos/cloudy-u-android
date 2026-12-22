package app.sterna.ui.message

/**
 * The two tag families of the reading panel (#1661), decided as data so a test can execute the rule.
 *
 * A tag is classified by the NAME THE READER SEES (a mailbox's display name, or a user keyword),
 * by its first character only:
 *
 *   META     the name starts with a letter A-Z ("A*" ... "Z*" read as a glob: "Fa Gov", "Inbox")
 *   PROJECT  the name starts with a digit 1-9 ("1*" ... "9*": "1 Website", "42 - Ops")
 *   OTHER    anything else (a leading 0, an emoji, punctuation, an empty name)
 *
 * OTHER tags ride along with the Project section, so a tag never disappears behind a family it does
 * not belong to. This is the ONE classification function of the app: the strip under the sender and
 * the full message details both ask it, so they cannot disagree.
 */
enum class TagClass { META, PROJECT, OTHER }

/** The family [name] belongs to. Null, blank and non-ASCII leading characters are [TagClass.OTHER]. */
fun classifyTagName(name: String?): TagClass {
    val first = name?.trimStart()?.firstOrNull() ?: return TagClass.OTHER
    return when (first) {
        in 'A'..'Z', in 'a'..'z' -> TagClass.META
        in '1'..'9' -> TagClass.PROJECT
        else -> TagClass.OTHER
    }
}

/** The two sections the reading panel draws, in the order it draws them. */
enum class TagSectionKind { PROJECT, META }

/** One section and the tags it holds. Never empty: [tagSections] drops a section with no tag. */
class TagSection(val kind: TagSectionKind, val tags: List<MessageTag>)

/**
 * [tags] split into the Project section (project tags, then the unclassified ones) and the Meta
 * section, Project first. The incoming order is kept inside each family, and EVERY tag lands in
 * exactly one section. A section with nothing in it is not returned, so it costs no height.
 */
fun tagSections(tags: List<MessageTag>): List<TagSection> {
    val project = mutableListOf<MessageTag>()
    val other = mutableListOf<MessageTag>()
    val meta = mutableListOf<MessageTag>()
    for (tag in tags) {
        when (classifyTagName(tag.label)) {
            TagClass.PROJECT -> project += tag
            TagClass.META -> meta += tag
            TagClass.OTHER -> other += tag
        }
    }
    val sections = mutableListOf<TagSection>()
    if (project.isNotEmpty() || other.isNotEmpty()) {
        sections += TagSection(TagSectionKind.PROJECT, project + other)
    }
    if (meta.isNotEmpty()) sections += TagSection(TagSectionKind.META, meta)
    return sections
}

/** The state a section opens in: Project tags are shown, Meta tags sit behind "See more". */
fun tagSectionExpandedByDefault(kind: TagSectionKind): Boolean = kind == TagSectionKind.PROJECT

// ── #2180 the four tag FAMILIES of the reading panel ─────────────────────────────────────────────
//
// The two-section split above (PROJECT / META, #1661) is kept exactly as it was: the details sheet
// still prints it, and every tag still lands in exactly one of its sections. The reading panel's
// strip under the sender draws FOUR families instead, each one a section-title folder on the server
// (`I___ ACTIONS`, `00___ PROJ`, `a___ SENDER`, and the A0..G0 meta views):
//
//   ACTIONS  the content tags: Questions / Waiting on Me / Done, Alerts / Informs, Others
//   PROJ     00___ PROJ: 10 Me, 20 Work, 30 C3, 90 Others (and the numbered folders under them)
//   SENDER   a___ SENDER: one tag per sender, under a category folder (aa Travel ...)
//   META     the A0..G0 views, and any tag no other family claims by a leading letter
//
// A tag is decided by the FIRST name on its way down from the root ([MessageTag.path] then its own
// label) that names a family, so a sender tag called `skyscanner.net` is a SENDER tag because of the
// `a___` it hangs under. A tag with no family-naming ancestor falls back to the #1661 first-character
// rule, so nothing that was classified before is classified differently.
//
// #2214 the server tree is the declared 10/20/30/40 one, and every tag keeps the family it had:
//
//   ACTIONS  3A___ Actions (3A1..3A3, was I___), 2B___ Info (2B1..2BZ, was II___ and IIIa) and
//            2C___ Bulk (2C1 Ads, 2C2 Spam, was IIIb and the 93 Junk folder)
//   PROJ     2A___ Proj: 2A1 Me, 2A2 Work, 2A3 C3, 2AZ Others (was 00___), and everything under them
//   SENDER   10___ SENDER and its 1A..1Z category folders (was a___ and aa..zz)
//   META     40___ META and its 4A..4H axes (was A___ and A0..G0), 3B___ CRM and 3C___ Priority (CRM
//            and E0 PRIORITY were META before, by the first-character rule and by A0..G0)
//
// The roots 20___ PROJ and 30___ PIPES name no family on purpose: each holds two families, so the
// header under it decides. The #2180 names keep their own rules beside these, so a rollback of the
// server tree (rollback-2214.sh) is drawn exactly as before.

/** The four families, in the order the panel draws them. */
enum class TagFamily { ACTIONS, PROJ, SENDER, META }

/** The panel's section order, decided as data so a test can assert it. */
val TAG_FAMILY_ORDER: List<TagFamily> = listOf(TagFamily.ACTIONS, TagFamily.PROJ, TagFamily.SENDER, TagFamily.META)

/** Each family's emoji, drawn before its title. */
fun tagFamilyEmoji(family: TagFamily): String = when (family) {
    TagFamily.ACTIONS -> "\u26A1"
    TagFamily.PROJ -> "\uD83D\uDCC1"
    TagFamily.SENDER -> "\uD83D\uDCC7"
    TagFamily.META -> "\uD83D\uDDC2\uFE0F"
}

/** One family and the tags it holds. Never empty: [tagFamilySections] drops a family with no tag. */
class TagFamilySection(val family: TagFamily, val tags: List<MessageTag>)

private val ACTIONS_NAME = Regex("^I{1,3}(___|[a-z]\\s)")
private val PROJ_NAME = Regex("^00___")
private val SENDER_SECTION_NAME = Regex("^a___")
private val SENDER_GROUP_NAME = Regex("^[a-z]{2}\\s[^\\u0000-\\u007F]")
private val META_NAME = Regex("^(A\\.___|A___|[A-G]0 _ |[A-G]0\\s|[A-G][a-z]\\s)")

// #2214 the declared codes: a header ends in ___ (2B___, 2A1___), a leaf is the code and one space (2B1 , 2AZ ).
private val ACTIONS_CODE = Regex("^(2B|2C|3A)([0-9Z]?___|[0-9Z]\\s)")
private val PROJ_CODE = Regex("^2A[0-9A-Za-z]*(-[0-9]+)?(___|\\s)")
private val SENDER_CODE = Regex("^(10___|1[A-Z]([0-9]?___|[0-9]\\s))")
private val META_CODE = Regex("^(40___|4[A-Z]([0-9]?___|[0-9]\\s)|3[BC]([0-9]?___|[0-9]\\s))")

/** The family a single folder NAME declares, or null when the name says nothing. */
private fun familyNamedBy(name: String): TagFamily? {
    val n = name.trimStart()
    return when {
        ACTIONS_NAME.containsMatchIn(n) || ACTIONS_CODE.containsMatchIn(n) -> TagFamily.ACTIONS
        PROJ_NAME.containsMatchIn(n) || PROJ_CODE.containsMatchIn(n) -> TagFamily.PROJ
        SENDER_SECTION_NAME.containsMatchIn(n) || SENDER_GROUP_NAME.containsMatchIn(n) || SENDER_CODE.containsMatchIn(n) -> TagFamily.SENDER
        META_NAME.containsMatchIn(n) || META_CODE.containsMatchIn(n) -> TagFamily.META
        else -> null
    }
}

/** The family [tag] belongs to. Total: every tag has exactly one. */
fun tagFamilyOf(tag: MessageTag): TagFamily {
    for (name in tag.path + tag.label) familyNamedBy(name)?.let { return it }
    return when (classifyTagName(tag.label)) {
        TagClass.META -> TagFamily.META
        TagClass.PROJECT, TagClass.OTHER -> TagFamily.PROJ
    }
}

/**
 * [tags] split into the four families, in [TAG_FAMILY_ORDER]. The incoming order is kept inside each
 * family and EVERY tag lands in exactly one; a family with nothing in it is not returned, so it
 * costs no height.
 */
fun tagFamilySections(tags: List<MessageTag>): List<TagFamilySection> {
    val byFamily = tags.groupBy { tagFamilyOf(it) }
    return TAG_FAMILY_ORDER.mapNotNull { family ->
        byFamily[family]?.takeIf { it.isNotEmpty() }?.let { TagFamilySection(family, it) }
    }
}

/** The state a family opens in: Action and Proj tags are shown, Sender and Meta tags sit collapsed. */
fun tagFamilyExpandedByDefault(family: TagFamily): Boolean =
    family == TagFamily.ACTIONS || family == TagFamily.PROJ
