#!/usr/bin/env bash
# #2264 Cloud Me > Profile is the default shared Profile. Every leaf page its former content had (account-ui.json: Personal Info, Configs) is still a
# page of Cloud Me: a fragment account_ui with that section and page, the Connect > Repos door for configs/repos, or, for Others > Me (the account
# card), the Profile itself. A mutant that loses one host must turn red. Static, no build.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
exec python3 -I - "$APP" <<'PY'
import glob, json, os, sys
app = sys.argv[1]
ui = json.load(open(os.path.join(app, "../ab_cloud-libs-shared/libs/account-ui/account-ui.json")))
leaves = []
def walk(section, p):
    if p.get("pages"):
        for q in p["pages"]: walk(section, q)
    else:
        leaves.append((section, p["id"], p.get("render", "")))
for s in ui["sections"]:
    for p in s.get("pages", []): walk(s["id"], p)
pages = {}
for f in glob.glob(os.path.join(app, "data/ui/**/*.json"), recursive=True):
    d = json.load(open(f, encoding="utf-8"))
    pages[os.path.relpath(f, os.path.join(app, "data/ui"))] = [b for b in d if isinstance(b, dict)] if isinstance(d, list) else []

def lost(pages):
    hosted = {(b.get("section"), b.get("page")) for bs in pages.values() for b in bs if b.get("id") == "account_ui"}
    doors = {b.get("id") for bs in pages.values() for b in bs}
    # the Pay Cards page draws Cloud Account's card page itself, beside the vault's cards
    src = open(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme/BuroScreens.kt"), encoding="utf-8").read()
    if any(b.get("id") == "iddd" and b.get("view") == "paycards" for bs in pages.values() for b in bs) and 'AccountUiPage("personal", "cards")' in src: hosted.add(("personal", "cards"))
    # #2536 ID > IDs draws Cloud Account's hand-typed IDs page itself, behind a toggle beside the Wallet's documents
    ids = open(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme/VaultScrollScreens.kt"), encoding="utf-8").read()
    if any(b.get("id") == "wallet_scroll" and b.get("page") == "ids" and b.get("title") for bs in pages.values() for b in bs) and 'AccountUiPage("personal", "ids")' in ids: hosted.add(("personal", "ids"))
    out = []
    for section, page, render in leaves:
        if (section, page) in hosted: continue
        if render == "configs:repos" and "connect_repos" in doors: continue
        if render == "host:me" and "app_profile" in doors: continue
        out.append("%s/%s" % (section, page))
    return out

fail = 0
gone = lost(pages)
if len(leaves) < 14: print("  FAIL: only %d leaves read" % len(leaves)); fail = 1
if gone: print("  FAIL: no Cloud Me page hosts %s" % gone); fail = 1
else: print("  PASS: all %d former Profile pages are hosted" % len(leaves))
if [b.get("id") for b in pages.get("profile/profile.json", [])] != ["app_profile"]: print("  FAIL: Profile is not the shared Profile"); fail = 1
else: print("  PASS: Profile draws the shared Profile")
for name, victim in (("IDs loses its page", "id/ids.json"), ("Infra loses its page", "declarative/fleet-configs/cfg-infra.json")):
    if victim in pages and lost({k: v for k, v in pages.items() if k != victim}): print("  PASS: mutant %s turns red" % name)
    else: print("  FAIL: mutant %s stays green" % name); fail = 1
print("== RESULT: %d failed ==" % fail)
sys.exit(1 if fail else 0)
PY
