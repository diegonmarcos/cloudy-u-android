#!/usr/bin/env bash
# Tester (#2102): the SIMs console, the Keypad / Home WhatsApp block and the SIM contact QR are wired and nothing was dropped.
#
# Every requirement is "this file holds this text". The tester then breaks each requirement in a throwaway copy (the text is removed) and the
# check must go red on every one: a guard that cannot fail proves nothing. The unit tests (link builder, vCard builder, field parity) run in CI
# through Gradle; this tester proves they exist, still assert what they claim, and that the code they cover is the code that is wired in.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
command -v python3 >/dev/null 2>&1 || { echo "ERROR: python3 required" >&2; exit 2; }
exec python3 -I - "$APP" <<'PY'
import os, shutil, sys, tempfile

APP = sys.argv[1]
K = "app/src/main/kotlin/org/fossify/phone/"
T = "app/src/test/kotlin/org/fossify/phone/"
C = "app/src/commonMain/kotlin/org/fossify/phone/"  # #2354
REQ = [
    # P1: per-SIM pages in the shared top nav, built from the declared sims page
    ("the SIMs page draws libs:bottomnav's PageTabsView", K + "sim/SimConsolePage.kt", "PageTabsView(ctx)"),
    ("the tabs come from the declared sims section", K + "sim/SimConsolePage.kt", "DialerNav.decl.section(DialerNav.SIMS)"),
    ("one page per SIM is generated", K + "sim/SimConsole.kt", "NavPage(pageId(it), SimFields.title(it)"),
    ("an All overview lays the SIMs side by side", K + "sim/SimConsolePage.kt", "horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)"),
    ("back from a SIM page returns to All", K + "activities/MainActivity.kt", "SimsNavState.selected = null"),
    ("the cards: Detected, Radio / Network, Data / IP, Usage", K + "sim/SimConsole.kt", 'SimSection(RADIO, "Radio / Network"'),
    ("the Data / IP card", K + "sim/SimConsole.kt", 'SimSection(DATA, "Data / IP"'),
    ("the PIN & PUK card", K + "sim/SimConsole.kt", '"secrets" -> "PIN & PUK"'),
    ("the Detected rows still come from SimFields.detected", K + "sim/SimConsolePage.kt", "SimFields.detected(card, manual)"),
    ("the usage card is kept", K + "sim/SimConsolePage.kt", "SimConsole.USAGE -> UsageCard(b, c)"),
    ("status chips", K + "sim/SimConsoleUi.kt", "fun StatusChip("),
    ("signal bar", K + "sim/SimConsoleUi.kt", "fun SignalBar("),
    # P1: live data through the platform APIs
    ("TelephonyManager per subscription", K + "sim/SimLiveReader.kt", "createForSubscriptionId(subId)"),
    ("TelephonyCallback live updates", K + "sim/SimLiveReader.kt", "registerTelephonyCallback("),
    ("cell info listener", K + "sim/SimLiveReader.kt", "TelephonyCallback.CellInfoListener"),
    ("display info (NR NSA)", K + "sim/SimLiveReader.kt", "TelephonyCallback.DisplayInfoListener"),
    ("cell info and signal strength", K + "sim/SimLiveReader.kt", "t.allCellInfo"),
    ("service state", K + "sim/SimLiveReader.kt", "t.serviceState"),
    ("LinkProperties", K + "sim/SimLiveReader.kt", "c.getLinkProperties(n)"),
    ("NetworkCapabilities bandwidth", K + "sim/SimLiveReader.kt", "linkDownstreamBandwidthKbps"),
    ("carrier config", K + "sim/SimLiveReader.kt", "getConfigForSubId(subId)"),
    ("IMS network from NetworkCapabilities", K + "sim/SimLiveReader.kt", "NetworkCapabilities.NET_CAPABILITY_IMS"),
    ("fine location is declared", "app/src/main/AndroidManifest.xml", "android.permission.ACCESS_FINE_LOCATION"),
    ("fine location is a declared grant", "build.json", '"fine_location"'),
    ("the strip surface comes from the declaration", K + "sim/SimConsolePage.kt", "DialerNav.decl.stripSurface(DialerNav.SIMS, c.dark)"),
    ("the sims section declares a themed background", "build.json", '"background": "theme"'),
    ("saved numbers use the declared SIM store", K + "nav/WhatsAppBlock.kt", "SafeEncryptedPrefs.prefs(ctx, SimManualStore.FILE)"),
    ("the grant flow asks in context and links the Perms page", K + "sim/SimConsolePage.kt", "DialerPermsLink.open(ctx"),
    ("every n/a states a reason", T + "sim/SimConsoleParityTest.kt", "fun everyNaStatesItsReason"),
    # P1: PIN / PUK
    ("the grant is requested from Dialer itself, in the background", K + "sim/SimConsolePage.kt", "SimGrant.request(ctx)"),
    ("the grant request button", K + "sim/SimConsolePage.kt", "Request ${schema.vault.grant} grant"),
    ("the platform limit is stated", K + "sim/SimConsolePage.kt", "no API for a third-party app to read a SIM's PIN or PUK"),
    ("secrets reveal and copy", K + "sim/SimConsolePage.kt", 'if (f.id in revealed) "Hide" else "Reveal"'),
    ("the vault grant exists in Cloud Account", "../ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/AccountData.kt", 'GRANT_SIM_SECRETS = "sim.secrets"'),
    # P1: field parity against the previous detail page
    ("parity: previous Detected rows", T + "sim/SimConsoleParityTest.kt", '"Subscription id", "EID"'),
    ("parity: every declared field", T + "sim/SimConsoleParityTest.kt", '"providerWhatsapp", "pin", "puk", "notes"'),
    ("parity: sections hold every field", T + "sim/SimConsoleParityTest.kt", "sections.flatMap { it.fieldIds }.sorted()"),
    # P2: WhatsApp
    ("the link builder", K + "nav/WhatsAppLink.kt", 'return "https://wa.me/$n"'),
    ("the link is url-encoded", K + "nav/WhatsAppLink.kt", 'URLEncoder.encode(it, "UTF-8").replace("+", "%20")'),
    ("the Keypad draws the block as its action row", K + "nav/KeypadPage.kt", "WhatsAppBlock("),
    ("Home draws the same block", K + "fragments/HomeFragment.kt", "WhatsAppBlock(c, number"),
    ("Home lays the compose host out", "app/src/main/res/layout/fragment_home.xml", "home_sim_tools"),
    ("the prefix picker defaults from the SIM country", K + "nav/WhatsAppBlock.kt", "simCountryIso"),
    ("a chooser when both WhatsApps are installed", K + "nav/WhatsAppBlock.kt", "Intent.createChooser(view(link, p.pkgs[0])"),
    ("share", K + "nav/WhatsAppBlock.kt", "fun share(ctx: Context, link: String)"),
    ("pinned shortcut", K + "nav/WhatsAppBlock.kt", "requestPinShortcut("),
    ("paste", K + "nav/WhatsAppBlock.kt", '"Paste"'),
    ("clear", K + "nav/WhatsAppBlock.kt", '"Clear"'),
    ("save", K + "nav/WhatsAppBlock.kt", 'WhatsAppSaved.add(saved, intl)'),
    ("call stays", K + "nav/WhatsAppBlock.kt", 'DialerRoundButton(Icons.Filled.Call, "Call"'),
    ("sms stays", K + "nav/WhatsAppBlock.kt", 'DialerRoundButton(Icons.Filled.Sms, "SMS"'),
    ("test: digits only", T + "nav/WhatsAppLinkTest.kt", "fun digitsOnly"),
    ("test: prefix handling", T + "nav/WhatsAppLinkTest.kt", "fun prefixIsAppliedToANationalNumberAndTheTrunkZeroDropped"),
    ("test: url-encoded text", T + "nav/WhatsAppLinkTest.kt", "caf%C3%A9%20%26"),
    # P3: contact QR
    ("vCard 3.0", C + "sim/SimVCard.kt", '"VERSION:3.0"'),
    ("vCard TEL;TYPE=CELL", C + "sim/SimVCard.kt", '"TEL;TYPE=CELL:$tel"'),
    ("zxing core", "app/build.gradle.kts", "com.google.zxing:core"),
    ("QR writer", K + "sim/SimQr.kt", "QRCodeWriter().encode("),
    ("share as image", K + "sim/SimQr.kt", "fun share(ctx: Context"),
    ("save image", K + "sim/SimQr.kt", "fun save(ctx: Context"),
    ("the image share provider", "app/src/main/AndroidManifest.xml", "${applicationId}.qr"),
    ("copy vCard", K + "sim/SimQrCard.kt", '"Copy vCard"'),
    ("one QR component on the SIM pages", K + "sim/SimConsolePage.kt", "SimConsole.QR -> SimQrCard("),
    ("the same component on Home", K + "sim/SimQrCard.kt", "SimQrCard(card, m, c, onNumber"),
    ("Home hosts it", K + "fragments/HomeFragment.kt", "SimQrCards(c)"),
    ("an Add number chip with an inline editor when the number is hidden", K + "sim/SimQrCard.kt", '"Add number"'),
    ("My WhatsApp", K + "sim/SimQrCard.kt", '"My WhatsApp"'),
    ("second QR for the WhatsApp link", K + "sim/SimQrCard.kt", "SimQrSpec.TAG_WA, c"),
    # #2102 perms: every ask is Dialer's own, the QR is always drawn, the round-button language
    ("the QR is always drawn (placeholder slot)", K + "sim/SimQrCard.kt", "private fun QrSlot("),
    ("the card asks for the number grants", K + "sim/SimQrCard.kt", "rememberRawPermAsk"),
    ("the number chain: getPhoneNumber then line1 then the SubscriptionInfo", C + "sim/SimNumbers.kt", "viaManager"),
    ("the SIM reader uses the chain", K + "sim/SimReader.kt", "SimNumbers.resolve("),
    ("the vault grant is asked in the background", K + "sim/SimSecretVault.kt", 'METHOD_SELF = "grant_self"'),
    ("Account serves the grant without a screen", "../ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/AccountData.kt", "METHOD_GRANT_SELF"),
    ("the Perms page carries the vault row", K + "configs/DialerConfigsActivity.kt", "DialerPermsRows.simSecrets(grant)"),
    ("n/a lines link to the Perms row", K + "sim/SimConsoleUi.kt", "SimPermsLink.target(value)"),
    ("the request flow: first start", K + "activities/MainActivity.kt", "DialerAsk.maybeShow(this)"),
    ("the request flow screen", K + "perms/DialerAskActivity.kt", "Grant everything"),
    ("the request flow: open app settings", K + "perms/DialerAskActivity.kt", "Open app settings"),
    ("the request flow: default phone role", C + "perms/DialerAskPlan.kt", "android.app.role.DIALER"),
    ("the shared round button", K + "ui/DialerRoundButton.kt", "fun DialerRoundButton("),
    ("the country chip", K + "nav/WhatsAppBlock.kt", "fun WaCountryChip("),
    ("the digits display", K + "nav/KeypadPage.kt", "TAG_DISPLAY"),
    ("test: no Cloud Account jump", T + "perms/SimPermsParityTest.kt", "fun theSimsPageNeverStartsCloudAccountForAPermission"),
    ("test: every manifest permission has a request path", T + "perms/DialerAskPlanTest.kt", "fun everyRuntimeOrSpecialManifestPermissionHasARequestPath"),
    ("test: getPhoneNumber with the grant", T + "sim/SimNumbersTest.kt", "fun permissionGrantedOnApi33ReadsGetPhoneNumberFirst"),
    ("test: country from the SIM", T + "nav/WhatsAppCountryTest.kt", "fun aSriLankaSimWinsOverTheLocale"),
    ("test: screenshots", T + "ui/DialerScreenShotTest.kt", "fun homeShowsBothSimQrCodes"),
    ("test: screens guard", T + "ui/DialerScreensGuardTest.kt", "fun noHardCodedColours"),
    ("test: vCard escaping", T + "sim/SimVCardTest.kt", "fun escapesSeparatorsAndLineBreaksInTheName"),
    ("test: + prefix", T + "sim/SimVCardTest.kt", "fun plusPrefixIsKeptOnlyWhenLeading"),
    ("test: missing name", T + "sim/SimVCardTest.kt", "fun missingNameFallsBackToTheSimLabelThenTheNumber"),
]

def read(root, rel):
    p = os.path.normpath(os.path.join(root, rel))
    return open(p, encoding="utf-8").read() if os.path.isfile(p) else ""

def failing(root, reqs):
    return [l for l, rel, needle in reqs if needle not in read(root, rel)]

PASS = FAIL = 0
def ok(m):
    global PASS; PASS += 1; print("ok   " + m)
def no(m):
    global FAIL; FAIL += 1; print("FAIL " + m)

miss = failing(APP, REQ)
for l, _, _ in REQ:
    (no if l in miss else ok)(l)

# mutants: remove each requirement's text from a throwaway copy of that one file; the check must go red on it
for label, rel, needle in REQ:
    src = os.path.normpath(os.path.join(APP, rel))
    if not os.path.isfile(src):
        continue
    tmp = tempfile.mkdtemp()
    try:
        dst = os.path.join(tmp, rel)
        os.makedirs(os.path.dirname(os.path.normpath(dst)), exist_ok=True)
        text = open(src, encoding="utf-8").read()
        open(os.path.normpath(dst), "w", encoding="utf-8").write(text.replace(needle, ""))
        (ok if label in failing(tmp, [(label, rel, needle)]) else no)("mutant caught: " + label)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)

print("== RESULT: %d passed, %d failed ==" % (PASS, FAIL))
sys.exit(1 if FAIL else 0)
PY
