# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-perms-guard.py ───
#!/usr/bin/env python3
"""#1360 fleet permissions guard: every permission an app's code needs is declared, granted from one page, asked at
first run, and checked on the helper app that does the work.

Usage: cloud-android-perms-guard.py [ROOT] [--matrix] [--write]
  ROOT      repo root (default .)
  --matrix  print the audit matrix (app x permission) and exit 0
  --write   (re)generate the app-perms dataset data/fleet/app-perms.json (one entry per package) from every app's build.json::perms
Policy: 1_cicd/src/data/perms-guard.json (code signatures, cross-app engines, waivers).
Exit 1 on any finding. Rules:
  P1 code -> build.json   a permission-gated API in the app's own code needs its catalogue id in perms.needs
  P2 build.json -> manifest  a declared id that has a manifest permission (or service) is in the merged manifest
  P3 manifest -> build.json  every catalogue-known permission the merged manifest asks is in perms.needs
  P4 engines              code that runs work in another app (cld.termux, its shared-store provider) declares that
                          helper in perms.helpers with what it needs, the helper's own perms.needs holds it, and the
                          manifest can see the helper package (<queries>)
  P5 the page             a Gradle app links libs:perms and the one dataset data/fleet/app-perms.json (keyed by package,
                          served at runtime by Cloud Store, read through libs:fleet-data-client) holds its build.json::perms
                          (what the Perms page, first run and the failure prompt read); a baked assets/app-perms.json copy is red (#1547); an app with its own
                          declared Perms section (ui.general.perms) lists every manifest permission there too
  P6 first run            perms.first_run is "libs:perms" (PermsFirstRun) or "own:<File.kt>" naming a file that exists
  P8 merged cap (#1550)  a permission an app NEEDS that a compiled shared lib caps with android:maxSdkVersion below the
                          app's target_sdk (libs:bluetooth caps ACCESS_FINE_LOCATION at 30) is dropped from the merged
                          manifest on newer devices unless the app's own manifest declares it with
                          tools:remove="android:maxSdkVersion"
  P9 manifest parity (#2104) every <uses-permission> of the merged manifest (app + linked libs) is drawn on the Perms page: a
                          catalogue row (perms.needs), a covered family (health.*, BIND_*, battery/exact-alarm ids) or a row of
                          libs:perms ManifestPerms, whose reason is in assets/manifest-perm-reasons.json; a reason for a
                          permission no manifest asks for is red too (both sides compared)
  P10 no jump (#2104)     no app but Cloud Account launches Cloud Account (or sends the person there in text) for a permission or
                          a vault grant: policy account_jump (launch / text patterns, allow, tolerated, pending)
  P14 API usage (#2104)   a permission-requiring API outside the catalogue (Vibrator, WakeLock, ConnectivityManager, Wifi, NFC,
                          biometrics, boot receiver, foreground service, call APIs, ...; 1_cicd/src/data/perms-api-signatures.json) in the
                          app's code or the shared libs it compiles needs its permission in the merged manifest
  P15 foreground types    every android:foregroundServiceType in the merged manifest has its FOREGROUND_SERVICE_<TYPE> permission
  P16 in-context grants   code that calls Cloud Account's provider wraps the call in libs:perms GrantRetry (a missing grant is asked right there), or is baselined with a reason
  P12 request path (#2104) every runtime / special / app-op id in perms.needs has a request path in the app's own code: libs:perms
                          first run (+ the Perms page) or the app's own first_run file, which must itself ask
  P13 vault grants (#2104) the app's code uses a vault/fleet grant (policy 1_cicd/src/data/perms-grants.json signals) only when
                          perms.grants declares it; every declared id is in the catalogue; the dataset carries the label and why
  P7 one place (#1515)    no app code outside libs:perms and the app's declared Perms page (policy one_place.allow) calls
                          requestPermissions / RequestPermission(s), opens a special-access or App-info settings intent, or runs
                          `pm grant` / `appops set`. one_place.exceptions are declared in data (bgpolicy acts on OTHER apps);
                          one_place.baseline lists the sites not moved yet (path or dir/ prefix + reason), may only shrink
                          (baseline_max), and an entry that no longer violates must be dropped. one_place.forks (#1515 strict)
                          names each vendored upstream fork (dir prefix + why) and EVERY file in it that asks, with the exact
                          tokens it uses: an unlisted file, an unlisted token, or a listed file / token that no longer asks
                          is red, so a fork exemption can never cover new code
"""
import glob
import json
import os
import sys as _sys
_sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cloud_android_lib_closure as _lc  # noqa: E402
import re
import sys

ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
ROOT = ARGS[0] if ARGS else "."
MATRIX = "--matrix" in sys.argv
WRITE = "--write" in sys.argv
POLICY_REL = "1_cicd/src/data/perms-guard.json"
CAT_REL = "fleet-private-data/perms-catalogue.json"   # #1566 fleet-private: CI materialises it
ASSET = "app-perms.json"   # the OLD per-app baked copy: now forbidden
DATASET_REL = "data/fleet/app-perms.json"
APISIG_REL = "1_cicd/src/data/perms-api-signatures.json"   # #2104 permission-requiring APIs outside the catalogue
GRANTS_REL = "1_cicd/src/data/perms-grants.json"   # #2104 the vault/fleet grant catalogue (label, why, code signals)
# #1546 the fleet index the Perms page reads for "used by fleet apps" and the per-app filter (libs:perms FleetPerms)
FLEET_REL = "data/fleet/fleet-perms.json"   # #1547 runtime dataset shared/fleet-perms (Cloud Store), never an asset of libs:perms
SKIP_DIRS = {"build", "test", "androidTest", "testDebug", "node_modules", ".gradle", "debug", "z_archive", ".git", "intermediates"}


def read(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return None


def strip(text):
    """Comments out, newlines kept (so a finding's line number is the file's)."""
    return re.sub(r"(?<![:\\\"])//[^\n]*|/\*.*?\*/|<!--.*?-->", lambda m: "\n" * m.group(0).count("\n"), text, flags=re.S)


def manifest_of(app_dir, bj):
    rel = (bj.get("perms") or {}).get("manifest")
    if rel:
        return os.path.join(app_dir, rel)
    best = None
    # sorted: glob order is filesystem-dependent, and a tie (or a library that also has an <application>) must not decide
    # which module is the app. A module dir named "app" wins, then the shallowest, then the path.
    def rank(m):
        mod = os.path.relpath(m, app_dir).split(os.sep)[:-3]
        return (0 if mod and mod[-1] == "app" else 1, m.count(os.sep), m)
    for m in sorted(glob.glob(os.path.join(app_dir, "**/src/main/AndroidManifest.xml"), recursive=True)):
        parts = set(os.path.relpath(m, app_dir).split(os.sep))
        if parts & SKIP_DIRS:
            continue
        if "<application" not in (read(m) or ""):
            continue
        if best is None or rank(m) < rank(best):
            best = m
    return best


def module_dirs(app_dir, bj):
    out = []
    mods = dict(bj.get("modules") or {})
    mods.update((bj.get("build") or {}).get("modules") or {})
    for name, v in mods.items():
        if name.startswith("_"):
            continue
        d = v.get("dir") if isinstance(v, dict) else None
        if d:
            out.append(os.path.normpath(os.path.join(app_dir, d)))
        elif name.startswith("libs:"):
            out.append(os.path.join(ROOT, "ab_cloud-libs-shared/libs", name[5:]))
    return out


def settings_files(app_dir, man):
    """The Gradle settings of the root that builds [man] (the nearest ancestor holding one)."""
    d = os.path.dirname(man)
    while d.startswith(app_dir):
        found = [p for p in (os.path.join(d, "settings.gradle"), os.path.join(d, "settings.gradle.kts")) if os.path.exists(p)]
        if found:
            return found
        if d == app_dir:
            break
        d = os.path.dirname(d)
    return []


def package_of(bj, man):
    """build.json::android.application_id, else the applicationId of the Gradle module that owns [man]."""
    pkg = (bj.get("android") or {}).get("application_id")
    if pkg:
        return pkg
    module = os.path.dirname(os.path.dirname(os.path.dirname(man)))
    for f in ("build.gradle", "build.gradle.kts"):
        m = re.search(r"""applicationId\s*=?\s*['"]([\w.]+)['"]""", strip(read(os.path.join(module, f)) or ""))
        if m:
            return m.group(1)
    return None


def mods_of(bj):
    return set(bj.get("modules") or {}) | set((bj.get("build") or {}).get("modules") or {})


def includes(app_dir, man, bj, lib):
    """True when the app's Gradle root builds libs:<lib>: build.json modules (the loop settings read them) or an
    explicit include / a listOf(...) loop in settings."""
    if "libs:" + lib in mods_of(bj):
        return True
    for s in settings_files(app_dir, man):
        t = strip(read(s) or "")
        if re.search(r"""include\s*\(?\s*['"]:libs:%s['"]""" % re.escape(lib), t):
            return True
        for m in re.finditer(r"(?:listOf\(|\[)([^\])]*)[\])]\s*\.?\s*(?:forEach|each)?", t):
            if re.search(r"""['"]%s['"]""" % re.escape(lib), m.group(1)) and "libs" in t[m.end():m.end() + 400]:
                return True
    return False


def links_perms(app_dir, bj, man=None):
    return includes(app_dir, man or os.path.join(app_dir, "x"), bj, "perms")


def manifest_perms(text):
    t = strip(text or "")
    perms = set(re.findall(r'<uses-permission(?:-sdk-23)?\s[^>]*android:name="([^"]+)"', t))
    services = set(re.findall(r'android:permission="(android\.permission\.BIND_[A-Z_]+)"', t))
    queries = set(re.findall(r'<package\s+android:name="([^"]+)"', t))
    return perms, services, queries

# #1550 the merged-manifest caps and overrides for a permission: a library that declares a permission with
# android:maxSdkVersion caps it at that SDK in the merged manifest (dropped from requestedPermissions above it),
# unless the app's own manifest declares the same permission with tools:remove="android:maxSdkVersion".
def capped_perms(text):
    out = {}
    for m in re.finditer(r'<uses-permission(?:-sdk-23)?\s([^>]*?)/?>', strip(text or "")):
        attrs = m.group(1)
        nm = re.search(r'android:name="([^"]+)"', attrs)
        mx = re.search(r'android:maxSdkVersion="(\d+)"', attrs)
        if nm and mx:
            out[nm.group(1)] = min(out.get(nm.group(1), 1 << 30), int(mx.group(1)))
    return out

def uncapped_overrides(text):
    out = set()
    for m in re.finditer(r'<uses-permission(?:-sdk-23)?\s([^>]*?)/?>', strip(text or "")):
        attrs = m.group(1)
        nm = re.search(r'android:name="([^"]+)"', attrs)
        if nm and 'tools:remove="android:maxSdkVersion"' in attrs:
            out.add(nm.group(1))
    return out


SERVICE_IDS = {
    "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE": "notification_listener",
    "android.permission.BIND_ACCESSIBILITY_SERVICE": "accessibility",
    "android.permission.BIND_DEVICE_ADMIN": "device_admin",
    "android.permission.BIND_VPN_SERVICE": "vpn",
}


def ids_of_manifest(cat, perms, services):
    """The catalogue ids a manifest asks for (normal-install permissions with no grant step are not catalogue ids)."""
    by_perm = {}
    for e in cat["entries"]:
        p = e.get("permission")
        if p and e["kind"] != "adb_only":
            by_perm.setdefault(p, e["id"])
    ids = {by_perm[p] for p in perms if p in by_perm}
    ids |= {SERVICE_IDS[s] for s in services if s in SERVICE_IDS}
    if "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in perms:
        ids.add("battery_opt")
    if "android.permission.USE_EXACT_ALARM" in perms:
        ids.add("exact_alarm")
    if any(p.startswith("android.permission.health.") for p in perms):
        ids.add("health_connect")
    return ids


def satisfied_by_manifest(cat, need, perms, services):
    e = next((x for x in cat["entries"] if x["id"] == need), None)
    if e is None:
        return False
    if need == "health_connect":
        return any(p.startswith("android.permission.health.") for p in perms)
    if need == "battery_opt":
        return "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in perms
    if need == "exact_alarm":
        return bool({"android.permission.SCHEDULE_EXACT_ALARM", "android.permission.USE_EXACT_ALARM"} & perms)
    svc = [s for s, i in SERVICE_IDS.items() if i == need]
    if svc:
        return bool(set(svc) & services)
    p = e.get("permission")
    if not p or e["kind"] == "adb_only" or e.get("check") in ("manual", "standby_bucket"):
        return True
    return p in perms


def code_files(app_dir, extra_skip):
    for dirpath, dirnames, filenames in os.walk(app_dir):
        rel = os.path.relpath(dirpath, app_dir).replace(os.sep, "/")
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS and not d.startswith(".")
                       and not any((rel + "/" + d).lstrip("./").startswith(x) for x in extra_skip)]
        for f in filenames:
            if f.endswith((".kt", ".java")):
                yield os.path.join(dirpath, f)


def main_code(path):
    """#2216 the code an APK ships: src/main, and src/commonMain (the UI an app or lib shares with its wasm; the Android build compiles it too)."""
    p = path.replace(os.sep, "/")
    return "/src/main/" in p or "/src/androidMain/" in p or "/src/commonMain/" in p


def scan(app_dir, policy, extra_skip):
    """{catalogue id or engine name: first file:line that needs it}"""
    sigs = [(i, re.compile(rx)) for i, rxs in policy["signatures"].items() for rx in rxs]
    engs = [(n, re.compile(rx)) for n, e in policy["engines"].items() for rx in e["code"]]
    found = {}
    for f in code_files(app_dir, extra_skip):
        if not main_code(f):
            continue
        text = strip(read(f) or "")
        for i, rx in sigs + engs:
            if i in found:
                continue
            m = rx.search(text)
            if m:
                found[i] = "%s:%d" % (os.path.relpath(f, ROOT), text[:m.start()].count("\n") + 1)
    return found


def one_place(policy, apps):
    """P7: {file: [tokens]} of asker code outside the allowed Perms places, as findings."""
    op = policy.get("one_place")
    if not op:
        return []
    bad = []
    tokens, allow = op["tokens"], op["allow"]
    exc = [(e["path"], set(e["tokens"]), e.get("why", "")) for e in op.get("exceptions", [])]
    forks = op.get("forks", {})
    fork_seen = {}
    for fd, fk in forks.items():
        if fd.startswith("_"):
            continue
        if len(fk.get("why", "")) < 20:
            bad.append("policy: one_place.forks[%s] needs a why" % fd)
        for fp in fk.get("files", {}):
            if not fp.startswith(fd):
                bad.append("policy: one_place.forks[%s] lists %s, which is not inside the fork" % (fd, fp))
    base = {k: v for k, v in op.get("baseline", {}).items() if not k.startswith("_")}
    hit_base = set()
    for e in op.get("exceptions", []):
        if len(e.get("why", "")) < 20:
            bad.append("policy: one_place exception %s needs a why" % e["path"])
    seen = 0
    for name, (app_dir, bj, man) in sorted(apps.items()):
        for f in code_files(app_dir, []):
            rel = os.path.relpath(f, ROOT).replace(os.sep, "/")
            if "/src/" not in rel or any(a in rel for a in allow):
                continue
            seen += 1
            text = strip(read(f) or "")
            toks = {t for t in tokens if t in text}
            for path, etoks, _ in exc:
                if rel.startswith(path):
                    toks -= etoks
            if not toks:
                continue
            fd = next((d for d in forks if not d.startswith("_") and rel.startswith(d)), None)
            if fd is not None:
                listed = set(forks[fd].get("files", {}).get(rel, []))
                fork_seen[rel] = toks
                extra = toks - listed
                if extra:
                    bad.append("P7 %s (vendored fork %s) asks with %s, which one_place.forks does not list for this file: route it to the Perms page, or list the exact file and token with the fork's why" % (rel, fd, ", ".join(sorted(extra))))
                continue
            key = next((k for k in base if rel == k or (k.endswith("/") and rel.startswith(k))), None)
            if key:
                hit_base.add(key)
                continue
            bad.append("P7 %s asks or grants a permission outside the Perms page (%s): move it into a Perms row, or the app's Perms page is not in one_place.allow" % (rel, ", ".join(sorted(toks))))
    if seen < op.get("min_files", 200):
        bad.append("P7 scanned only %d files: the guard lost the fleet" % seen)
    for k, v in base.items():
        if not isinstance(v, str) or len(v) < 12:
            bad.append("policy: one_place.baseline[%s] needs a reason" % k)
        if k not in hit_base:
            bad.append("policy: one_place.baseline[%s] no longer violates: drop it (the list only shrinks)" % k)
    for fd, fk in forks.items():
        if fd.startswith("_"):
            continue
        for fp, ftoks in fk.get("files", {}).items():
            gone = set(ftoks) - fork_seen.get(fp, set())
            if gone:
                bad.append("policy: one_place.forks[%s] lists %s for %s, which no longer asks with it: drop it (the list only shrinks)" % (fd, ", ".join(sorted(gone)), fp))
    cap = op.get("baseline_max")
    if cap is not None and len(base) > cap:
        bad.append("policy: one_place.baseline has %d entries, more than baseline_max %d (the list may only shrink)" % (len(base), cap))
    return bad


GRANT_CAT = {}


def entry_of(perms):
    out = {
        "needs": perms.get("needs", []),
        "first_run": perms.get("first_run", "libs:perms"),
        "helpers": [{k: h[k] for k in ("package", "label", "needs", "why") if k in h} for h in perms.get("helpers", [])],
    }
    # #2102 vault grants the app asks from its OWN Perms page (never by opening the grant owner's app): [{grant, owner, why}]
    if perms.get("vault_grants"):
        out["vault_grants"] = [{k: g[k] for k in ("grant", "owner", "why") if k in g} for g in perms["vault_grants"]]
    if perms.get("apk_variance"):   # #2104 where the built APK differs from the repo manifests, with the reason (the merged-APK check skips these)
        out["apk_variance"] = perms["apk_variance"]
    if perms.get("grants"):   # #2104 the vault/fleet grants the app's own Perms page shows, asks and re-checks
        out["grants"] = [{"id": g, "label": GRANT_CAT.get(g, {}).get("label", g), "why": GRANT_CAT.get(g, {}).get("why", "")} for g in perms["grants"]]
    return out


def dataset_body(apps_by_pkg):
    out = {
        "schemaVersion": 1,
        "_doc": "GENERATED from every app's build.json::perms by 1_cicd/src/scripts/cloud-android-perms-guard.py --write. DO NOT EDIT. ONE runtime dataset keyed by package (it replaces the 40 baked assets/app-perms.json copies, #1547): Cloud Store serves it as shared/app-perms, libs:perms (AppPerms) reads it through libs:fleet-data-client: the Perms page rows, Grant all, first run and PermsGate.",
        "apps": {k: apps_by_pkg[k] for k in sorted(apps_by_pkg)},
    }
    return json.dumps(out, indent=1, sort_keys=False) + "\n"


def fleet_body(rows):
    out = {
        "schemaVersion": 1,
        "_doc": "GENERATED from every fleet app's build.json::perms by 1_cicd/src/scripts/cloud-android-perms-guard.py --write. DO NOT EDIT. Runtime dataset shared/fleet-perms (served by Cloud Store, #1547; no baked asset) read by libs:perms (FleetPerms) through libs:fleet-data-client: which fleet app needs which catalogue id (#1546).",
        "apps": rows,
    }
    return json.dumps(out, indent=1, sort_keys=False) + "\n"


def reason_hit(reasons, name):
    """The reason for a manifest permission name: exact, or a `*suffix` key (placeholder-named custom permissions)."""
    if name in reasons:
        return name
    return next((k for k in reasons if k.startswith("*") and name.endswith(k[1:])), None)


def covered_by_catalogue(cat, name):
    """A manifest permission a catalogue row (or its family) already draws on the Perms page."""
    if name in {e.get("permission") for e in cat["entries"]}:
        return True
    return (name in ("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "android.permission.USE_EXACT_ALARM", "android.permission.SCHEDULE_EXACT_ALARM")
            or name.startswith("android.permission.health.") or name.startswith("android.permission.BIND_"))


def jumps(policy):
    """P10: code that launches Cloud Account, or prose that sends the person there, outside the declared places."""
    aj = policy.get("account_jump")
    if not aj:
        return []
    bad = []
    launch = [re.compile(r) for r in aj["launch"]]
    text = [re.compile(r) for r in aj["text"]]
    allow = aj.get("allow", [])
    tol = {k: v for k, v in aj.get("tolerated", {}).items()}
    pend = aj.get("pending", {})
    hit_tol = set()
    scanned = 0
    for dirpath, dirnames, filenames in os.walk(ROOT):
        rel_d = os.path.relpath(dirpath, ROOT).replace(os.sep, "/")
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS and not d.startswith(".") and not (rel_d == "." and d.startswith(("a0_", "4_", "9_", "0_", "1_", "2_", "3_")))]
        for f in filenames:
            if not f.endswith((".kt", ".java", ".xml")) or (f.endswith(".xml") and f != "strings.xml"):
                continue
            path = os.path.join(dirpath, f)
            rel = os.path.relpath(path, ROOT).replace(os.sep, "/")
            if "/src/" not in rel or any(rel.startswith(a) for a in allow):
                continue
            scanned += 1
            t = strip(read(path) or "")
            for kind, rxs in (("launches Cloud Account", launch), ("sends the person to Cloud Account in text", text)):
                m = next((x for x in (r.search(t) for r in rxs) if x), None)
                if not m:
                    continue
                if rel in pend:
                    continue
                if rel in tol and kind.startswith("launches"):
                    hit_tol.add(rel)
                    continue
                bad.append("P10 %s:%d %s (%s): the app asks for and shows its permissions and grants on its OWN Configs > Perms page (libs:perms, perms.grants), "
                           "Cloud Account only serves the vault values in the background" % (rel, t[:m.start()].count("\n") + 1, kind, m.group(0)[:40]))
    if scanned < aj.get("min_files", 200):
        bad.append("P10 scanned only %d files: the guard lost the fleet" % scanned)
    for k, v in tol.items():
        if not isinstance(v, str) or len(v) < 20:
            bad.append("policy: account_jump.tolerated[%s] needs a reason" % k)
        if k not in hit_tol:
            bad.append("policy: account_jump.tolerated[%s] no longer launches Cloud Account: drop it (the list only shrinks)" % k)
    for k, v in pend.items():
        if not isinstance(v, str) or len(v) < 20:
            bad.append("policy: account_jump.pending[%s] needs a reason" % k)
    cap = aj.get("tolerated_max")
    if cap is not None and len(tol) > cap:
        bad.append("policy: account_jump.tolerated has %d entries, more than tolerated_max %d (the list may only shrink)" % (len(tol), cap))
    return bad



def jit_grants(policy):
    """P16 (#2104): code that calls Cloud Account's provider asks a missing grant in context (libs:perms GrantRetry), or is baselined with a reason."""
    jg = policy.get("jit_grants")
    if not jg:
        return []
    call = re.compile(jg["call"])
    uses = re.compile(jg["account"])
    base = {k: v for k, v in jg.get("baseline", {}).items() if not k.startswith("_")}
    allow = jg.get("allow", [])
    hit_base, bad = set(), []
    for dirpath, dirnames, filenames in os.walk(ROOT):
        rel_d = os.path.relpath(dirpath, ROOT).replace(os.sep, "/")
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS and not d.startswith(".") and not (rel_d == "." and d.startswith(("a0_", "4_", "9_", "0_", "1_", "2_", "3_")))]
        for f in filenames:
            if not f.endswith(".kt"):
                continue
            rel = os.path.relpath(os.path.join(dirpath, f), ROOT).replace(os.sep, "/")
            if not main_code(rel) or any(rel.startswith(a) for a in allow):
                continue
            t = strip(read(os.path.join(dirpath, f)) or "")
            if not (call.search(t) and uses.search(t)) or "GrantRetry" in t:
                continue
            if rel in base:
                hit_base.add(rel)
                continue
            bad.append("P16 %s calls Cloud Account's provider without asking a missing grant in context: wrap the call in GrantRetry.ensureBundle(ctx, <grant>) { ... } (libs:perms), or baseline it with a reason" % rel)
    for k, v in base.items():
        if not isinstance(v, str) or len(v) < 20:
            bad.append("policy: jit_grants.baseline[%s] needs a reason" % k)
        if k not in hit_base:
            bad.append("policy: jit_grants.baseline[%s] no longer violates: drop it (the list only shrinks)" % k)
    cap = jg.get("baseline_max")
    if cap is not None and len(base) > cap:
        bad.append("policy: jit_grants.baseline has %d entries, more than baseline_max %d" % (len(base), cap))
    return bad


def main():
    bad = []
    policy = json.loads(read(os.environ.get("PERMS_GUARD_POLICY") or os.path.join(ROOT, POLICY_REL)) or "{}")
    cat = json.loads(read(os.environ.get("PERMS_GUARD_CATALOGUE") or os.path.join(ROOT, CAT_REL)) or '{"entries": []}')
    cat_ids = {e["id"] for e in cat["entries"]}
    gcat = json.loads(read(os.path.join(ROOT, GRANTS_REL)) or '{"grants": {}}')
    GRANT_CAT.clear()
    GRANT_CAT.update(gcat.get("grants", {}))
    reasons = {k: v for k, v in json.loads(read(os.path.join(ROOT, policy.get("reasons_asset", "x"))) or "{}").items() if not k.startswith("_")}
    reasons_used = set()
    apisig = json.loads(read(os.path.join(ROOT, APISIG_REL)) or '{"signatures": {}}')
    api_rx = [(perm, re.compile("|".join(rxs))) for perm, rxs in apisig.get("signatures", {}).items()]
    fgs_types = apisig.get("foreground_service_types", {})
    api_cache = {}
    exempt = policy.get("not_android", {})
    apps = {}
    for bjp in sorted(glob.glob(os.path.join(ROOT, "a[acd]_*/build.json"))):
        app_dir = os.path.dirname(bjp)
        name = os.path.basename(app_dir)
        try:
            bj = json.loads(read(bjp))
        except Exception:
            continue
        man = manifest_of(app_dir, bj)
        if not man:
            if name not in exempt and (bj.get("android") or {}).get("application_id"):
                bad.append("%s: has an application_id but no AndroidManifest.xml with <application> (set perms.manifest or list it in not_android)" % name)
            continue
        apps[name] = (app_dir, bj, man)
    packages = {}
    for name, (d, bj, man) in apps.items():
        pkg = package_of(bj, man)
        if pkg:
            packages[pkg] = name
    matrix = {}
    fleet = []
    dataset = {}
    # #1550 P8 inputs: every shared-lib manifest's maxSdkVersion caps, and the dependency edges/libs (computed once).
    _lc_edges = _lc.lib_edges(ROOT)
    _lc_libs = _lc.shared_libs(ROOT)
    lib_caps = {}  # lib dir name -> {perm: maxSdk}
    for g in glob.glob(os.path.join(ROOT, _lc.SHARED_LIBS, "*")):
        if not os.path.isdir(g):
            continue
        caps = {}
        for lm in [m for ss in ("main", "androidMain") for m in glob.glob(os.path.join(g, "**/src", ss, "AndroidManifest.xml"), recursive=True)]:
            if set(os.path.relpath(lm, g).split(os.sep)) & SKIP_DIRS:
                continue
            for k, v in capped_perms(read(lm)).items():
                caps[k] = min(caps.get(k, 1 << 30), v)
        if caps:
            lib_caps[os.path.basename(g)] = caps
    perm_by_id = {e["id"]: e.get("permission") for e in cat["entries"] if e.get("permission")}
    for name, (app_dir, bj, man) in sorted(apps.items()):
        perms = bj.get("perms")
        perms_ok = isinstance(perms, dict)
        perms = perms if perms_ok else {}
        needs = list(perms.get("needs", []))
        waived = perms.get("waived", {})
        mperms, mservices, mqueries = manifest_perms(read(man))
        merged_p, merged_s = set(mperms), set(mservices)
        others = [os.path.join(md, "src", ss, "AndroidManifest.xml") for md in module_dirs(app_dir, bj) for ss in ("main", "androidMain")]   # #2463 a KMP lib
        others += [m for m in glob.glob(os.path.join(app_dir, "**/src/main/AndroidManifest.xml"), recursive=True)
                   if not set(os.path.relpath(m, app_dir).split(os.sep)) & SKIP_DIRS]
        for om in others:
            p2, s2, q2 = manifest_perms(read(om))
            merged_p |= p2
            merged_s |= s2
            mqueries |= q2
        found = scan(app_dir, policy, policy.get("scan_skip", {}).get(name, []))
        code_ids = {k for k in found if k in cat_ids}
        for k, by in policy.get("implied_by", {}).items():
            if k in code_ids and (set(by) & (set(needs) | ids_of_manifest(cat, merged_p, merged_s))):
                code_ids.discard(k)
        man_ids = ids_of_manifest(cat, merged_p, merged_s)
        gradle = bool(settings_files(app_dir, man))
        linked = includes(app_dir, man, bj, "perms")
        row = {"code": found, "manifest": sorted(man_ids), "declared": needs, "helpers": perms.get("helpers", []),
               "links_perms": linked, "first_run": perms.get("first_run"), "gaps": []}
        matrix[name] = row
        if needs or perms.get("helpers"):
            fleet.append({"app": name, "package": package_of(bj, man) or "", "label": bj.get("name") or name,
                          "needs": needs, "helpers": [h.get("package", "") for h in perms.get("helpers", [])],
                          **({"vault_grants": [g.get("grant", "") for g in perms["vault_grants"]]} if perms.get("vault_grants") else {})})

        def gap(msg):
            row["gaps"].append(msg)
            bad.append("%s: %s" % (name, msg))

        if not perms_ok:
            gap("build.json has no `perms` block (needs / helpers / first_run)")
        for i in needs:
            if i not in cat_ids:
                gap("perms.needs names %r, which is not a libs:perms catalogue id" % i)
        for i in sorted(code_ids - set(needs) - set(waived)):
            gap("P1 code needs %s (%s) but build.json::perms.needs does not declare it" % (i, found[i]))
        variance = perms.get("apk_variance", {})
        for k, why in variance.items():
            if not isinstance(why, str) or len(why) < 20:
                gap("P9 perms.apk_variance[%s] needs a reason (at least 20 characters)" % k)
            elif k not in cat_ids and not k.startswith(("android.", "com.")):
                gap("P9 perms.apk_variance[%s] is neither a catalogue id nor a permission name" % k)
        for i in needs:
            if i in variance:
                continue
            if i in cat_ids and not satisfied_by_manifest(cat, i, merged_p, merged_s):
                gap("P2 perms.needs declares %s but the manifest (with its libs) does not ask for it" % i)
        for i in sorted(man_ids - set(needs) - set(waived)):
            gap("P3 the manifest asks for %s but build.json::perms.needs does not declare it (the Perms page would not list it)" % i)
        # P8 (#1550) a needed permission a compiled lib caps with maxSdkVersion below the app's target_sdk is dropped from the
        # merged manifest on newer devices (owner SM-A376B / API 36 was stuck on Approximate) unless the app strips the cap.
        if gradle:
            tgt = int(((bj.get("android") or {}).get("target_sdk")) or ((bj.get("android") or {}).get("compile_sdk")) or 0)
            compiled = set(_lc.inputs(ROOT, name, _lc_edges, _lc_libs))
            own_overrides = uncapped_overrides(read(man))
            capped_here = {}  # perm -> (lib, maxSdk)
            for lib in sorted(compiled):
                for perm, mx in (lib_caps.get(lib) or {}).items():
                    if mx < tgt and (perm not in capped_here or mx < capped_here[perm][1]):
                        capped_here[perm] = (lib, mx)
            for i in needs:
                perm = perm_by_id.get(i)
                if perm and perm in capped_here and perm not in own_overrides:
                    lib, mx = capped_here[perm]
                    gap("P8 %s (%s) is declared with maxSdkVersion=%d by libs:%s, which the app compiles, so the merged manifest "
                        "drops it above API %d (target_sdk=%d); declare it in %s/app/src/main/AndroidManifest.xml with "
                        "tools:remove=\"android:maxSdkVersion\"" % (i, perm, mx, lib, mx, tgt, name))
        for w, why in waived.items():
            if not isinstance(why, str) or len(why) < 12:
                gap("perms.waived[%s] needs a reason" % w)
        helpers = {h.get("package"): h for h in perms.get("helpers", [])}
        for eng_name, eng in policy["engines"].items():
            if eng_name not in found or name == packages.get(eng["package"]):
                continue
            h = helpers.get(eng["package"])
            if not h:
                gap("P4 code runs work in %s (%s, %s) but perms.helpers does not declare it" % (eng["package"], eng_name, found[eng_name]))
                continue
            for n in eng["needs"]:
                if n not in h.get("needs", []):
                    gap("P4 helper %s must declare %s (the %s engine needs it there)" % (eng["package"], n, eng_name))
        for pkg, h in helpers.items():
            if not h.get("why") or not h.get("label"):
                gap("P4 helper %s needs a label and a why" % pkg)
            owner = packages.get(pkg)
            if owner is None:
                gap("P4 helper %s is not a fleet app's application_id" % pkg)
            else:
                oneeds = (apps[owner][1].get("perms") or {}).get("needs", [])
                for n in h.get("needs", []):
                    if n not in oneeds:
                        gap("P4 helper %s (%s) does not declare %s in its own perms.needs" % (pkg, owner, n))
            if pkg not in mqueries and gradle:
                gap("P4 the manifest has no <queries><package android:name=\"%s\"/> so the helper's state cannot be read" % pkg)
        pending = policy.get("pending_page", {})
        wants_page = bool(needs or perms.get("helpers"))
        if includes(app_dir, man, bj, "ui-nav-bars") and not linked:
            gap("P5 links libs:ui-nav-bars (Configs > General > Perms is libs:perms' AppPermsSection) but not libs:perms")
        if name in pending:
            if linked or not wants_page:
                gap("P5 pending_page lists %s but it links libs:perms now (or needs nothing): drop it from the policy" % name)
        elif wants_page and not linked:
            if gradle:
                gap("P5 needs %s but does not link libs:perms, so nothing shows, grants or first-run asks them" % ",".join(needs))
            elif not perms.get("page"):
                gap("P5 a non-Gradle app must name the page that grants its permissions (perms.page)")
        if linked:
            baked = os.path.join(os.path.dirname(man), "assets", ASSET)
            if os.path.exists(baked):
                gap("P5 %s is a baked copy: app-perms is the runtime dataset %s (#1547), delete the file" % (os.path.relpath(baked, ROOT), DATASET_REL))
            pkg = policy.get("package_override", {}).get(name) or package_of(bj, man)
            if not pkg:
                gap("P5 no applicationId, so the app has no key in %s" % DATASET_REL)
            elif perms_ok:
                dataset[pkg] = entry_of(perms)
            # #2178 companion library APKs the app ships (release.companions[]: the rootfs wrappers): each is a real declaration
            # keyed by its own package, with NO grants, a stated why, and a manifest that must really request nothing.
            for c in (perms.get("companions") or []) if perms_ok else []:
                cpkg, cwhy, cdir = c.get("package"), c.get("why"), c.get("module_dir")
                if not cpkg or not cwhy or not cdir:
                    gap("P5 perms.companions entry needs package, module_dir and why: %r" % (c,))
                    continue
                cman = os.path.join(app_dir, cdir, "src/main/AndroidManifest.xml")
                cperms = manifest_perms(read(cman))[0] if os.path.exists(cman) else None
                if cperms is None:
                    gap("P5 companion %s: no manifest at %s" % (cpkg, os.path.relpath(cman, ROOT)))
                elif cperms:
                    gap("P5 companion %s declares no grants but %s requests %s" % (cpkg, os.path.relpath(cman, ROOT), ", ".join(sorted(cperms))))
                else:
                    dataset[cpkg] = {"needs": [], "first_run": "libs:perms", "helpers": [], "why": cwhy}
        gen = ((bj.get("ui") or {}).get("general") or {}).get("perms")
        if isinstance(gen, list):
            listed = {p for e in gen for p in e.get("permissions", [])}
            for p in sorted(mperms):
                if p in {e.get("permission") for e in cat["entries"]} and p not in listed:
                    gap("P5 Configs > General > Perms (ui.general.perms) does not list %s from the manifest" % p)
        # P9 (#2104) the merged manifest against the Perms page: each permission is a catalogue row, a covered family, or a ManifestPerms row with a reason
        reason_rows = 0
        for pm in sorted(merged_p):
            if covered_by_catalogue(cat, pm):
                continue
            reason_rows += 1
            hit = reason_hit(reasons, pm)
            if hit is None:
                gap("P9 the merged manifest asks for %s, which has no row on the Perms page: add it to %s with the reason the app needs it" % (pm, policy.get("reasons_asset")))
            else:
                reasons_used.add(hit)
        row["manifest_perms"] = len(merged_p)
        row["page_rows"] = len(needs) + reason_rows + len(perms.get("grants", [])) + len(perms.get("vault_grants", []))
        row["reason_rows"] = reason_rows
        # P14 (#2104) permission-requiring APIs outside the catalogue: the code (the app's own and the shared libs it compiles) must find the
        # permission in the merged manifest; P15 a foreground service type needs its FOREGROUND_SERVICE_<TYPE> permission
        if gradle:
            hits = {}
            dirs = [(app_dir, True)] + [(os.path.join(ROOT, _lc.SHARED_LIBS, l), False) for l in sorted(set(_lc.inputs(ROOT, name, _lc_edges, _lc_libs)))]
            for d, _own in dirs:
                for perm, rx in api_rx:
                    if perm in hits or perm in merged_p or perm in waived or perm in variance:
                        continue
                    key = (d, perm)
                    if key not in api_cache:
                        api_cache[key] = None
                        for f in code_files(d, policy.get("scan_skip", {}).get(name, []) if _own else []):
                            if not main_code(f):
                                continue
                            t = re.sub(r"(?m)^\s*import\s.*$", "", strip(read(f) or ""))
                            m = rx.search(t)
                            if m:
                                api_cache[key] = "%s:%d" % (os.path.relpath(f, ROOT), t[:m.start()].count("\n") + 1)
                                break
                    if api_cache[key]:
                        hits[perm] = api_cache[key]
            for perm, where in sorted(hits.items()):
                gap("P14 the code uses an API that needs %s (%s) but the merged manifest does not declare it" % (perm, where))
            fgs_all = set()
            for mf in [man] + others:
                for ft in re.findall(r'android:foregroundServiceType="([^"]+)"', strip(read(mf) or "")):
                    fgs_all |= set(ft.split("|"))
            for ft in sorted(fgs_all):
                suffix = fgs_types.get(ft)
                if suffix and "android.permission.FOREGROUND_SERVICE_" + suffix not in merged_p and "android.permission.FOREGROUND_SERVICE_" + suffix not in waived:
                    gap("P15 a service declares foregroundServiceType=%s but the merged manifest has no android.permission.FOREGROUND_SERVICE_%s" % (ft, suffix))
        # P12 (#2104) a request path for every runtime / special / app-op id: the shared first run + page, or the app's own file that asks
        kinds = {e["id"]: e["kind"] for e in cat["entries"]}
        askable = [i for i in needs if kinds.get(i) in ("runtime", "special", "appops")]
        frp = perms.get("first_run", "libs:perms")
        if askable:
            mf = re.match(r"own:(.+\.kt)$", str(frp))
            if frp == "libs:perms":
                if not linked and name not in pending:
                    gap("P12 %s need a request path but the app does not link libs:perms (no first run, no Perms page to ask from)" % ",".join(askable))
            elif mf:
                own_files = glob.glob(os.path.join(app_dir, "**", mf.group(1)), recursive=True)
                # the file may hand the asking to the app's declared Perms page files (one_place.allow), which ask for it
                own_files += [os.path.join(ROOT, a) for a in policy.get("one_place", {}).get("allow", []) if a.startswith(os.path.basename(app_dir) + "/") and os.path.isfile(os.path.join(ROOT, a))]
                if not any(re.search(r"requestPermissions\(|RequestPermission|RequestMultiplePermissions|rememberRawPermAsk|PermsFirstRun|PermsActivity\.intent|rememberAppPerms", strip(read(f) or "")) for f in own_files):
                    gap("P12 first_run %s asks nothing: %s need a request path (requestPermissions, or PermsFirstRun / PermsActivity.intent)" % (frp, ",".join(askable)))
        # P13 (#2104) vault / fleet grants: the code's grant signals against perms.grants
        grants = list(perms.get("grants", [])) + [g.get("grant", "") for g in perms.get("vault_grants", [])]   # #2102 the dialer's {grant, owner, why} form counts as declared
        for g in grants:
            if g not in GRANT_CAT:
                gap("P13 perms.grants names %r, which is not in %s" % (g, GRANTS_REL))
        if name not in gcat.get("account_exempt", []):
            sig_found = set()
            for g, spec in GRANT_CAT.items():
                rxs = [re.compile(x) for x in spec.get("signals", [])]
                for f in code_files(app_dir, policy.get("scan_skip", {}).get(name, [])):
                    if not main_code(f):
                        continue
                    t = strip(read(f) or "")
                    if any(r.search(t) for r in rxs):
                        sig_found.add(g)
                        break
            for lib, gs in gcat.get("via_libs", {}).items():
                if includes(app_dir, man, bj, lib):
                    sig_found |= set(gs)
            for g in sorted(sig_found - set(grants) - set(waived)):
                gap("P13 the code uses the %s vault grant but perms.grants does not declare it (its Perms row would not exist)" % g)
        fr = perms.get("first_run", "libs:perms")
        if fr != "libs:perms":
            m = re.match(r"own:(.+\.kt)$", str(fr))
            if not m or not glob.glob(os.path.join(app_dir, "**", m.group(1)), recursive=True):
                gap("P6 perms.first_run %r is neither libs:perms nor own:<File.kt> naming an existing file" % fr)

    fleet_path = os.path.join(ROOT, FLEET_REL)
    fleet_want = fleet_body(fleet)
    if WRITE:
        os.makedirs(os.path.dirname(fleet_path), exist_ok=True)
        with open(fleet_path, "w", encoding="utf-8") as f:
            f.write(fleet_want)
    elif os.path.isdir(os.path.dirname(fleet_path)) and read(fleet_path) != fleet_want:
        bad.append("P8 %s is missing or stale: run cloud-android-perms-guard.py --write" % FLEET_REL)
    want = dataset_body(dataset)
    if WRITE:
        os.makedirs(os.path.dirname(os.path.join(ROOT, DATASET_REL)), exist_ok=True)
        with open(os.path.join(ROOT, DATASET_REL), "w", encoding="utf-8") as f:
            f.write(want)
    elif read(os.path.join(ROOT, DATASET_REL)) != want:
        bad.append("P5 %s is missing or stale: run cloud-android-perms-guard.py --write" % DATASET_REL)
    bad += one_place(policy, apps)
    bad += jumps(policy)
    bad += jit_grants(policy)
    build_only = set(policy.get("reasons_build_only", []))   # reasons for permissions a dependency adds at merge time (never in a source manifest)
    for k in sorted(set(reasons) - reasons_used - build_only):
        bad.append("P9 %s has a reason on the Perms page but no manifest (app or linked lib) asks for it: drop it (both sides must match)" % k)
    pend = {k: v for k, v in policy.get("pending_page", {}).items() if not k.startswith("_")}
    for k, v in pend.items():
        if k not in apps:
            bad.append("policy: pending_page names %s, which is not a fleet app" % k)
        if not isinstance(v, str) or len(v) < 20:
            bad.append("policy: pending_page[%s] needs a reason" % k)
    cap = policy.get("pending_page_max")
    if cap is not None and len(pend) > cap:
        bad.append("policy: pending_page has %d apps, more than pending_page_max %d (the list may only shrink)" % (len(pend), cap))
    if MATRIX:
        for name, r in sorted(matrix.items()):
            print("%-30s manifest=%d page_rows=%d (catalogue %d + manifest-only %d + grants %d)" % (name, r.get("manifest_perms", 0), r.get("page_rows", 0), len(r["declared"]), r.get("reason_rows", 0), r.get("page_rows", 0) - len(r["declared"]) - r.get("reason_rows", 0)))
            print("%-34s code=%s manifest=%s declared=%s helpers=%s libs:perms=%s gaps=%d" % (
                name, ",".join(sorted(r["code"])) or "-", ",".join(r["manifest"]) or "-", ",".join(r["declared"]) or "-",
                ",".join(h.get("package", "?") for h in r["helpers"]) or "-", r["links_perms"], len(r["gaps"])))
        print(json.dumps({k: {"code": v["code"], "gaps": v["gaps"]} for k, v in matrix.items()}, indent=1), file=sys.stderr)
        return 0
    if WRITE:
        return 0
    for b in bad:
        print("FAIL " + b)
    print("perms guard: %d apps, %d findings" % (len(matrix), len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
