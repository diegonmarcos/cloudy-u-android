#!/usr/bin/env bash
# #2495 Morpheus, Watchdog and WatchTower are pages of Cloud C3 (AGI > Self Healing), not apps. No code or config may still name
# their packages, folders, ship workflows or launcher ids, outside the redirects and the records of the retirement:
#   R1  no live reference (with a mutant per kind of reference that must go red)
#   R2  the redirects are whole: retired list -> Cloud C3 page that build.json declares, and Cloud C3 ui.aliases for the old ids
# Prose is not a reference: documents, comments and `_doc` values are skipped. The broadcast actions
# com.diegonmarcos.watchdog.{WANTS,PUSH,LOG} name libs:watchdog's protocol, not a package, and do not match (a `.` follows).
set -u
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
export PYTHONDONTWRITEBYTECODE=1

python3 - "$ROOT" <<'PY'
import json, re, subprocess, sys

root = sys.argv[1]
A = r"(morpheus|watchdog|watchtower)"
REF = re.compile("|".join([
    r"com\.diegonmarcos\." + A + r"(?![.\w])",
    r"\bac_c3-" + A + r"\b",
    r"cloudy-u-android/\.github/workflows/ship-c3-" + A + r"\.yml",   # cloudy-u-linux has its own ship-c3-* for the desktop tools
    r"\bship-c3-watchtower\.yml",
    r"\bextapp:c3-" + A + r"\b",
]))
# the redirects and the records of the retirement
ALLOWED = {
    "ab_cloud-libs-shared/libs/appstore/src/main/assets/appstore-retired-apps.json",   # the redirect itself
    "ab_cloud-libs-shared/libs/appstore/src/test/java/com/diegonmarcos/superapp/appstore/RetiredAppsTest.kt",
    "ac_cloud-c3/app/src/test/resources/agents-2495.json",                             # frozen parity inventory
    "aa_cloud-superapp/test/data/apps-inventory-1756.json",                            # frozen parity inventory
    "aa_cloud-superapp/test/test-agent-apps-retired-2495.sh",
}
SKIP = re.compile(r"(^4_reports/|^a0_docs/|^a0_tasks/|^z_archive/|^_dotfiles/|^licenses/|(^|/)README[^/]*$|\.(md|html|canvas)$)")


def code_lines(path, text):
    if path.endswith(".json"):
        try:
            doc = json.loads(text)
        except ValueError:
            pass
        else:
            def walk(v):
                if isinstance(v, dict):
                    for k, x in v.items():
                        if not k.startswith(("_", "//")):
                            yield k
                            yield from walk(x)
                elif isinstance(v, list):
                    for x in v:
                        yield from walk(x)
                elif isinstance(v, str):
                    yield v
            yield from walk(doc)
            return
    for line in text.splitlines():
        if not line.lstrip().startswith(("#", "//", "*", "/*", "<!--")):
            yield line


def live(path, text):
    return [l.strip()[:120] for l in code_lines(path, text) if REF.search(l)]


files = subprocess.run(["git", "-C", root, "ls-files", "-z"], capture_output=True, check=True).stdout.decode().split("\0")
fail = 0
for p in files:
    if not p or p in ALLOWED or SKIP.search(p):
        continue
    try:
        with open(root + "/" + p, encoding="utf-8") as f:
            text = f.read()
    except (UnicodeDecodeError, FileNotFoundError, IsADirectoryError):
        continue
    if REF.search(text):
        for hit in live(p, text)[:3]:
            print("FAIL R1 %s: %s" % (p, hit))
            fail = 1

mutants = {
    "a package in a declaration": ("m.json", '{"install_package": "com.diegonmarcos.watchdog"}'),
    "a launcher id": ("m.json", '{"target": "extapp:c3-morpheus"}'),
    "a manifest query": ("m.xml", '<package android:name="com.diegonmarcos.watchtower" />'),
    "an app folder in a build matrix": ("m.yml", "app: [ac_c3-watchdog]"),
}
for label, (p, text) in mutants.items():
    if not live(p, text):
        print("FAIL mutant survived: " + label)
        fail = 1

with open(root + "/ab_cloud-libs-shared/libs/appstore/src/main/assets/appstore-retired-apps.json", encoding="utf-8") as f:
    retired = {e.get("external_id"): e for e in json.load(f)["apps"]}
with open(root + "/ac_cloud-c3/build.json", encoding="utf-8") as f:
    ui = json.load(f)["ui"]
for a in ("morpheus", "watchdog", "watchtower"):
    page = "agi/agi_healing_" + a
    e = retired.get("c3-" + a) or {}
    if e.get("replacement_target") != "extapp:cloud-c3#page:" + page:
        print("FAIL R2 c3-%s does not redirect to %s" % (a, page))
        fail = 1
    for old in (a, "c3-" + a):
        if ui["aliases"]["pages"].get(old) != page:
            print("FAIL R2 Cloud C3 ui.aliases.pages %r does not open %s" % (old, page))
            fail = 1
    if '"agi_healing_%s"' % a not in json.dumps(ui):
        print("FAIL R2 Cloud C3 declares no page agi_healing_" + a)
        fail = 1

print("FAIL" if fail else "PASS no live reference to the three retired apps; redirects whole")
sys.exit(fail)
PY
