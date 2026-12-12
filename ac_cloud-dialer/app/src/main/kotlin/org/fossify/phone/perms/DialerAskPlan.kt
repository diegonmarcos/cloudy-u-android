package org.fossify.phone.perms

/** What one step of Cloud Dialer's own request flow asks, and how. */
enum class AskKind { RUNTIME, SPECIAL, ROLE, VAULT }

/**
 * One step: [permissions] are the runtime permissions asked together in one system dialog; [special] is the manifest permission of a special-access
 * page ([catalogueId] names its libs:perms catalogue row, which opens the exact settings page); [role] is the RoleManager role.
 */
data class AskStep(
    val id: String, val title: String, val why: String, val kind: AskKind,
    val permissions: List<String> = emptyList(), val special: String = "", val catalogueId: String = "", val role: String = "",
)

/**
 * #2102 THE request plan of Cloud Dialer: every permission it needs, in the order the system requests are fired on first start and after an update
 * that adds a step (the asked ids are stored per step, so a new step asks once). Pure data and decisions (no android types): JVM-tested. The design
 * (a list of steps with a why, a sequence, a settings fallback) is the shape the fleet's shared request flow takes, so it can move into libs:perms.
 */
object DialerAskPlan {
    private const val P = "android.permission."
    const val NOTIFICATIONS = P + "POST_NOTIFICATIONS"
    const val SDK_NOTIFICATIONS = 33
    const val ROLE_DIALER = "android.app.role.DIALER"

    val STEPS: List<AskStep> = listOf(
        AskStep("phone", "Phone", "SIM list, operator, signal and the line number of each SIM (the SIMs page and the SIM QR codes).", AskKind.RUNTIME,
            listOf(P + "READ_PHONE_STATE", P + "READ_PHONE_NUMBERS")),
        AskStep("calls", "Make and answer calls", "Dial from the keypad and answer calls from the notification.", AskKind.RUNTIME,
            listOf(P + "CALL_PHONE", P + "ANSWER_PHONE_CALLS")),
        AskStep("contacts", "Contacts", "Names for numbers, contact search on the keypad, saving contacts.", AskKind.RUNTIME,
            listOf(P + "READ_CONTACTS", P + "WRITE_CONTACTS")),
        AskStep("call_log", "Call log", "Recent calls, call statistics and the screened-call history.", AskKind.RUNTIME,
            listOf(P + "READ_CALL_LOG", P + "WRITE_CALL_LOG")),
        AskStep("sms", "SMS and MMS", "Read, send and receive messages in the Messages tab.", AskKind.RUNTIME,
            listOf(P + "READ_SMS", P + "SEND_SMS", P + "RECEIVE_SMS", P + "RECEIVE_MMS", P + "RECEIVE_WAP_PUSH")),
        AskStep("location", "Location for cell info", "Android hides band, channel, PCI and cell id from an app without it. Never used for tracking.", AskKind.RUNTIME,
            listOf(P + "ACCESS_FINE_LOCATION", P + "ACCESS_COARSE_LOCATION")),
        AskStep("microphone", "Microphone", "Voice over the app's own calls.", AskKind.RUNTIME, listOf(P + "RECORD_AUDIO")),
        AskStep("notifications", "Notifications", "Missed calls, messages and the ongoing-call card.", AskKind.RUNTIME, listOf(NOTIFICATIONS)),
        AskStep("default_dialer", "Default phone app", "Android routes calls to the default dialer; without the role Cloud Dialer cannot place or screen them.", AskKind.ROLE, role = ROLE_DIALER),
        AskStep("overlay", "Display over other apps", "The incoming-call screen over whatever is open.", AskKind.SPECIAL, special = P + "SYSTEM_ALERT_WINDOW", catalogueId = "overlay"),
        AskStep("full_screen", "Full-screen call alerts", "Show the incoming call full screen when the phone is locked.", AskKind.SPECIAL, special = P + "USE_FULL_SCREEN_INTENT", catalogueId = "full_screen_intent"),
        AskStep("usage", "Usage access", "This month's mobile data usage on the SIMs page.", AskKind.SPECIAL, special = P + "PACKAGE_USAGE_STATS", catalogueId = "usage_access"),
        AskStep("install", "Install updates", "Cloud Dialer updates itself (the fleet updater).", AskKind.SPECIAL, special = P + "REQUEST_INSTALL_PACKAGES", catalogueId = "install_unknown"),
        AskStep("sim_secrets", "SIM PIN and PUK vault", "The sim.secrets grant: PIN and PUK are kept in the Cloud Account vault. Asked from here, served in the background.", AskKind.VAULT),
    )

    /** The runtime permissions of [step] that exist on [sdk] (notifications arrive with API 33). */
    fun applicable(step: AskStep, sdk: Int): List<String> = step.permissions.filter { it != NOTIFICATIONS || sdk >= SDK_NOTIFICATIONS }

    /** Every manifest permission the plan has a request path for: runtime ones, special ones. */
    fun covered(): Set<String> = STEPS.flatMap { it.permissions + listOfNotNull(it.special.ifEmpty { null }) }.toSet()

    /** The steps to put in front of the user: not held, and not shown before (a step added by an update has never been shown). */
    fun pending(held: (AskStep) -> Boolean, asked: Set<String>): List<AskStep> = STEPS.filter { it.id !in asked && !held(it) }

    /** The steps still missing, shown before or not (what the screen lists and Grant all walks). */
    fun missing(held: (AskStep) -> Boolean): List<AskStep> = STEPS.filter { !held(it) }

    /** A runtime step is permanently denied once it was asked, is missing, and Android will not show the dialog again. */
    fun permanentlyDenied(asked: Boolean, missing: List<String>, rationale: (String) -> Boolean): Boolean = asked && missing.isNotEmpty() && missing.none(rationale)
}
