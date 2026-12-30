#!/usr/bin/env bash
# test-contacts-nav: Cloud Contacts' Groups | Business | All | People | Configs layout (#1671, the #1625 / #1626 work moved
# here from Cloud Account), statically. The model itself (Business / People split, app-origin filters, default groups,
# persisted assignment) is ContactFacetsTest's (JVM).
#
# Holds that:
#  1. build.json::ui.bottom_nav is groups, business, all, people, configs (default all); each of the four is one page of
#     contacts.html with a tab-<id> panel that switchTab() draws; Configs declares general, perms, about (the fleet first
#     three) then the app's own import and channels, drawn with FleetConfigsExtensions.withTail + FleetConfigsPageBody;
#  2. the page renders the four facets from the bridge's fields (business, origins, categories, groups) and the
#     switchboard toggles a group through Native.setGroup; the bridge persists it (ContactFacets.encode) and sends them;
#  3. the default groups are Friends, Family, Job, Favorites;
#  4. the device source is behind READ_CONTACTS: declared in the manifest and perms.needs (contacts_read), read by the
#     bridge only after hasContactsPermission(), asked only through Configs > Perms (PermsLink, never requestPermissions);
#  5. #2490 the screens are Compose in src/commonMain (no WebView page); their field parity with the old contacts.html is PageParityTest's.
# Then each mutation is planted in a scratch copy and the check must go RED.
set -u
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
A="ac_cloud-contacts"

check() {
python3 - "$1" "$A" <<'PY'
import json, os, re, sys
root, A = sys.argv[1], sys.argv[2]
fails = 0
def ok(c, good, bad):
    global fails
    print(("  ok   " if c else "  FAIL ") + (good if c else bad))
    if not c: fails += 1
def rd(p):
    try:
        return open(os.path.join(root, p), encoding="utf-8").read()
    except OSError:
        return ""
K = f"{A}/app/src/main/java/com/diegonmarcos/cloudcontacts"
d = json.loads(rd(f"{A}/build.json") or "{}")
ui = d.get("ui") or {}
secs = {s.get("id"): s for s in ui.get("sections") or []}
C = f"{A}/app/src/commonMain/kotlin/com/diegonmarcos/cloudcontacts"
ma = rd(f"{C}/ui/ContactsApp.kt")
br = rd(f"{K}/ContactsHostAndroid.kt")
act = rd(f"{K}/MainActivity.kt")
fa = rd(f"{C}/facets/ContactFacets.kt")

# 1 nav
ok(ui.get("bottom_nav") == ["groups", "business", "all", "people", "configs"] and ui.get("default_section") == "all",
   "bottom nav Groups | Business | All | People | Configs, default All", f"bottom nav is {ui.get('bottom_nav')} default {ui.get('default_section')}")
web = ["groups", "business", "all", "people"]
ok(all([p.get("id") for p in (secs.get(s) or {}).get("pages") or []] == [s] for s in web),
   "each of Groups / Business / All / People is one page", "a contacts section is not exactly its own one page")
ok(all(f'"{s}"' in ma for s in ["groups", "business", "people", "import", "channels"]), "the Compose screens draw every section and Configs' own tabs",
   "a section or Configs tab has no screen")
cfg = [p.get("id") for p in (secs.get("configs") or {}).get("pages") or []]
ok(cfg == ["import", "channels", "general", "perms", "about"], "Configs: Import, Channels (own) then General, Perms, About (fleet, #1852)",
   f"Configs pages are {cfg}")
ok("FleetConfigsExtensions.withTail(" in ma and "FleetConfigsPageBody(" in ma and "isOptInTail(" in ma,
   "the Configs strip is the fleet default ({own} | Agents, Perms, Logcat, X-Ray App, About)", "the Configs strip is not drawn through withTail / FleetConfigsPageBody")
ok('page == "import" -> ImportPage(' in ma and 'page == "channels" -> ChannelsPage(' in ma,
   "Configs > Import / Channels open the Import / channel-registry screens", "Configs' own tabs do not reach their screens")
ok(not os.path.exists(os.path.join(root, f"{A}/app/src/main/assets/contacts.html")) and "WebView" not in ma + act,
   "no WebView page is left", "a WebView page is back")
# 2 facets
ok("it.business" in rd(f"{C}/ContactsData.kt") and '"cat:' in ma and '"org:' in ma,
   "Business / People split and the People origin + category chips", "the screens no longer filter by business / origin")
ok("fun toggle(" in ma and "ContactFacets.encode(" in ma and "ContactFacets.decode(" in ma and "host.groups = " in ma and '"contacts_groups"' in br,
   "a group toggle persists in the contacts_groups prefs", "the group assignment is no longer persisted")
# 3 default groups
m = re.search(r'DEFAULT_GROUPS: List<String> = listOf\(([^)]*)\)', fa)
ok(m and re.findall(r'"([^"]+)"', m.group(1)) == ["Friends", "Family", "Job", "Favorites"], "default groups Friends, Family, Job, Favorites",
   "the default groups drifted")
# 4 device source behind the permission
mf = rd(f"{A}/app/src/main/AndroidManifest.xml")
ok("android.permission.READ_CONTACTS" in mf and "contacts_read" in (d.get("perms") or {}).get("needs", []),
   "READ_CONTACTS declared (manifest + perms.needs contacts_read)", "READ_CONTACTS / contacts_read is not declared")
ok("if (permissionGranted()) raw += DeviceContacts.read(ctx)" in br,
   "the device contacts are read only while READ_CONTACTS is granted", "the device read is not gated on the permission")
ok("PermsLink.open(" in act and '"contacts_read"' in act and "requestPermissions" not in act + br,
   "the grant is asked from Configs > Perms (PermsLink), never by a runtime prompt here", "the grant is asked outside Configs > Perms")
ids = {p.get("id") for s in secs.values() for p in s.get("pages") or []}
ok({"people", "import", "about"} <= ids, "the earlier pages People, Import, About are all still declared", "an earlier page (people / import / about) is gone")
sys.exit(1 if fails else 0)
PY
}

echo "test-contacts-nav"
check "$ROOT" || exit 1

mutate() {  # mutate <label> <file> <old> <new>
  tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' RETURN
  mkdir -p "$tmp/$A"; cp -r "$ROOT/$A/build.json" "$ROOT/$A/app" "$tmp/$A/"
  python3 - "$tmp/$2" "$3" "$4" <<'PY' || { echo "  mutation not planted: $1"; return 1; }
import sys
p, a, b = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if a not in s: sys.exit(1)
open(p, "w", encoding="utf-8").write(s.replace(a, b, 1))
PY
  if check "$tmp" >/dev/null 2>&1; then echo "  mutation NOT caught: $1"; return 1; fi
  echo "  mutation caught: $1"
}
K="$A/app/src/main/java/com/diegonmarcos/cloudcontacts"
C="$A/app/src/commonMain/kotlin/com/diegonmarcos/cloudcontacts"
M=0
mutate "nav order swapped" "$A/build.json" '"groups",
      "business",' '"business",
      "groups",' || M=1
mutate "device read ungated" "$K/ContactsHostAndroid.kt" 'if (permissionGranted()) raw += DeviceContacts.read(ctx)' 'raw += DeviceContacts.read(ctx)' || M=1
mutate "a default group dropped" "$C/facets/ContactFacets.kt" '"Friends", "Family", "Job", "Favorites"' '"Friends", "Family", "Favorites"' || M=1
mutate "Configs tail dropped" "$C/ui/ContactsApp.kt" 'FleetConfigsExtensions.withTail(configs.pages)' 'configs.pages' || M=1
mutate "Import screen unreachable" "$C/ui/ContactsApp.kt" 'page == "import" -> ImportPage(' 'page == "imports" -> ImportPage(' || M=1
mutate "group toggle not persisted" "$C/ui/ContactsApp.kt" 'ContactFacets.encode(next)' 'next.toString()' || M=1
[ "$M" = 0 ] || exit 1
echo "test-contacts-nav: OK"
