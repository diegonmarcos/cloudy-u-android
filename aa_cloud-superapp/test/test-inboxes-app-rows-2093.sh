#!/usr/bin/env bash
# Tester (#2093): the Inboxes board draws each communication app's OWN list row, not the shared chat-row style. Cloud Mail (Compose drawer), Cloud
# Dialer (a View layout), Messenger (Element X) and Cloud Chat (Mattermost RN) cannot link their row into this APK, so libs:ui-kit KitAppRows draws it from the
# app's own numbers; this tester pins every number to the app's source file. Each check is proven red by a mutation of an in-memory copy.
#   R1 mail      KitAppRowSpec.Mail = PaneLayout.kt (row 32, label 12 / line 16) and the drawer's `%1$s  (%2$d)` label
#   R2 dialer    KitAppRowSpec.Dialer = item_recent_call.xml (card margins, avatar, min height) and the missed colour
#   R3 messenger KitAppRowSpec.Messenger = RoomSummaryRow.kt (min height 84, padding 16 / 11, gap 16) and AvatarSize.RoomListItem 52
#   R4 chat      KitAppRowSpec.Chat = channel_item.tsx (ROW_HEIGHT 40, icon 12 gap) and badge/index.tsx (22 / 26 / 12)
#   R5 board     InboxesDashView picks the row by app id: Mail, Dialer, Messenger, Chat each their own; SI keeps KitChatRow; every field (name, age, unread) is passed
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$(cd "$APP/.." && pwd)"
exec python3 -I - <<'PY'
import os, re, sys
ROOT = os.environ["ROOT"]
FILES = {
 "lib": "ab_cloud-libs-shared/libs/ui-kit/src/androidMain/kotlin/com/diegonmarcos/superapp/uikit/KitAppRows.kt",
 "view": "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/launcher/BoardsReportPanels.kt",
 "mailpane": "ac_cloud-mail/app/src/main/kotlin/app/sterna/ui/PaneLayout.kt",
 "mailstr": "ac_cloud-mail/app/src/main/res/values/strings.xml",
 "dial": "ac_cloud-dialer/app/src/main/res/layout/item_recent_call.xml",
 "dialdim": "ac_cloud-dialer/app/src/main/res/values/dimens.xml",
 "dialcol": "ac_cloud-dialer/app/src/main/res/values/colors.xml",
 "mx": "ac_cloud-matrix/features/home/impl/src/main/kotlin/io/element/android/features/home/impl/components/RoomSummaryRow.kt",
 "mxav": "ac_cloud-matrix/libraries/designsystem/src/main/kotlin/io/element/android/libraries/designsystem/components/avatar/AvatarSize.kt",
 "chat": "ac_cloud-chat/app/components/channel_item/channel_item.tsx",
 "badge": "ac_cloud-chat/app/components/badge/index.tsx",
}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def spec(lib, obj):
    m = re.search(r"object %s \{(.*?)\}\n" % obj, lib, re.S)
    return {k: int(v) for k, v in re.findall(r"const val (\w+) = (\d+)", m.group(1))} if m else {}
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]
def eq(what, got, want): return [] if got == want else ["%s is %r, the app has %r" % (what, got, want)]
def cnst(t, n):
    m = re.search(r"const val %s = (\d+)" % n, t); return int(m.group(1)) if m else None

def r1(f):
    s = spec(f["lib"], "Mail"); p = f["mailpane"]
    bad = eq("Mail.ROW_DP", s.get("ROW_DP"), cnst(p, "DRAWER_ROW_HEIGHT_DP")) + eq("Mail.LABEL_SP", s.get("LABEL_SP"), cnst(p, "FOLDER_LABEL_TEXT_SIZE_SP")) + eq("Mail.LINE_SP", s.get("LINE_SP"), cnst(p, "FOLDER_LABEL_LINE_HEIGHT_SP"))
    bad += need("Mail strings", f["mailstr"], ['<string name="inbox_folder_unread">%1$s  (%2$d)</string>'])
    bad += need("KitMailFolderRow", f["lib"], ['"$name  ($unread)"', "Mail.ROW_DP.dp"])
    return bad
def r2(f):
    s = spec(f["lib"], "Dialer"); x = f["dial"]; d = f["dialdim"]
    dim = lambda n: int(re.search(r'name="%s">(\d+)dp' % n, d).group(1))
    bad = eq("Dialer.AVATAR_DP", s.get("AVATAR_DP"), dim("recents_avatar_size")) + eq("Dialer.MARGIN_H_DP", s.get("MARGIN_H_DP"), dim("card_margin_horizontal"))
    bad += eq("Dialer.MARGIN_V_DP", s.get("MARGIN_V_DP"), dim("card_margin_vertical")) + eq("Dialer.MIN_DP", s.get("MIN_DP"), dim("list_row_minimum_height"))
    bad += need("item_recent_call.xml", x, ["@dimen/recents_avatar_size", "@dimen/list_row_minimum_height", 'android:textStyle="bold"', "item_recents_type"])
    bad += need("Dialer colors", f["dialcol"], ['<color name="color_missed_call">'])
    return bad
def r3(f):
    s = spec(f["lib"], "Messenger"); x = f["mx"]
    bad = eq("Messenger.MIN_DP", s.get("MIN_DP"), int(re.search(r"val minHeight = (\d+)\.dp", x).group(1)))
    bad += need("RoomSummaryRow.kt", x, [".padding(horizontal = %d.dp, vertical = %d.dp)" % (s.get("PAD_H_DP", -1), s.get("PAD_V_DP", -1)), "Spacer(modifier = Modifier.width(%d.dp))" % s.get("GAP_DP", -1)])
    bad += need("AvatarSize.kt", f["mxav"], ["RoomListItem(%d.dp)" % s.get("AVATAR_DP", -1)])
    return bad
def r4(f):
    s = spec(f["lib"], "Chat"); c = f["chat"]; b = f["badge"]
    bad = eq("Chat.ROW_DP", s.get("ROW_DP"), int(re.search(r"export const ROW_HEIGHT = (\d+);", c).group(1)))
    bad += need("channel_item.tsx", c, ["marginRight: %d," % s.get("ICON_GAP_DP", -1), "size={%d}" % s.get("ICON_DP", -1)])
    bad += need("badge/index.tsx", b, ["let fontSize = %d;" % s.get("BADGE_SP", -1), "let size = value < 0 ? 12 : %d;" % s.get("BADGE_DP", -1), "let minWidth = value < 0 ? size : %d;" % s.get("BADGE_MIN_DP", -1)])
    return bad
def r5(f):
    v = f["view"]
    return need("InboxesDashView", v, ['"cloud-mail" -> KitMailFolderRow(r.label, r.unread, 0, { onOpen(r.target) }, rc, tag, age)', '"cloud-dialer" -> KitDialerRecentRow(r.label, g.name, age, r.unread,',
        '"cloud-matrix" -> KitMessengerRoomRow(r.label, age, g.name, r.unread,', '"cloud-chat" -> KitChatChannelRow(r.label, glyphOf(r.kind), r.unread,', "else -> KitChatRow("])
TESTS = [("R1 mail", r1), ("R2 dialer", r2), ("R3 messenger", r3), ("R4 chat", r4), ("R5 board", r5)]
MUT = [
 ("Mail row taller than the drawer's", "R1 mail", "lib", "const val ROW_DP = 32", "const val ROW_DP = 48"),
 ("Mail label drops the count form", "R1 mail", "lib", '"$name  ($unread)"', '"$name"'),
 ("Dialer avatar resized", "R2 dialer", "lib", "const val AVATAR_DP = 40", "const val AVATAR_DP = 56"),
 ("Dialer margin drifts", "R2 dialer", "lib", "const val MARGIN_H_DP = 12", "const val MARGIN_H_DP = 16"),
 ("Messenger min height drifts", "R3 messenger", "lib", "const val MIN_DP = 84", "const val MIN_DP = 64"),
 ("Messenger avatar drifts", "R3 messenger", "lib", "const val AVATAR_DP = 52", "const val AVATAR_DP = 40"),
 ("Chat row drifts", "R4 chat", "lib", "const val ROW_DP = 40", "const val ROW_DP = 44"),
 ("Chat badge drifts", "R4 chat", "lib", "const val BADGE_DP = 22", "const val BADGE_DP = 18"),
 ("the app changes its own row (Mail)", "R1 mail", "mailpane", "const val DRAWER_ROW_HEIGHT_DP = 32", "const val DRAWER_ROW_HEIGHT_DP = 40"),
 ("the app changes its own row (Chat)", "R4 chat", "chat", "export const ROW_HEIGHT = 40;", "export const ROW_HEIGHT = 48;"),
 ("Dialer rows back to the chat row", "R5 board", "view", '"cloud-dialer" -> KitDialerRecentRow(', '"cloud-dialer" -> KitChatRow('),
 ("Messenger rows back to the chat row", "R5 board", "view", '"cloud-matrix" -> KitMessengerRoomRow(', '"cloud-matrix" -> KitChatRow('),
 ("Mail row loses its age", "R5 board", "view", "rc, tag, age)", "rc, tag)"),
]
def run(f): return {n: fn(f) for n, fn in TESTS}
base = load(); fails = 0
for n, r in run(base).items():
    print(("  PASS: " if not r else "  FAIL: ") + n + ("" if not r else " -- " + "; ".join(r))); fails += bool(r)
for name, target, key, old, new in MUT:
    f = dict(base)
    if old not in f[key]: print("  FAIL: mutation anchor missing: " + name); fails += 1; continue
    f[key] = f[key].replace(old, new, 1)
    red = [n for n, r in run(f).items() if r]
    if target in red: print("  PASS: mutation red: %s (%s)" % (name, target))
    else: print("  FAIL: mutation stayed green: %s (red: %s)" % (name, red)); fails += 1
print("%d passed, %d failed" % (len(TESTS) + len(MUT) - fails, fails))
sys.exit(1 if fails else 0)
PY
