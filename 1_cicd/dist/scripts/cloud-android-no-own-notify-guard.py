# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-no-own-notify-guard.py ───
#!/usr/bin/env python3
"""
cloud-android-no-own-notify-guard -- #2101: Cloud Mail and Cloud Store post no notification of their own.

WHY. Android draws a card for EVERY foreground-service notification: NotificationManagerService raises a NONE or MIN channel to
LOW when a foreground service posts on it ("Increase the importance of fgs/uij notifications"), so #2101's first fix (a blocked
"hidden" channel) left both apps' own cards in the shade beside the SuperApp's. Now the SuperApp binds their process (FleetHost)
and shows their card; the apps run no foreground service and post no keep-alive, progress or group-summary card.

RULES (ROOT is the repository root; SCOPE = Cloud Mail, Cloud Store, Cloud C3 Webserver and the libs code their background work runs)
  N1  no startForeground / startForegroundService / setForeground / setForegroundAsync / ForegroundInfo( / FleetNotify.startKeepAlive
      in SCOPE, except a file the allowlist names for that call
  N2  no NotificationManager[Compat].notify( (any `.notify(` call) and no FleetNotify.post( / postBackgroundSummary( / keepAliveNotification(
      in SCOPE, except a file the allowlist names for `notify`
  N3  a notification channel id is never declared with two different importances anywhere in the repo (Android keeps an existing
      channel's importance: a lower one on an upgraded phone is a no-op), and FleetNotify has no IMPORTANCE_NONE channel
  N4  every allowlist entry names a file that still makes that call (stale entries fail)
  N5  the hidden-channel approach is gone: no hiddenChannel( / `hidden = true` keep-alive in the repo's main sources

  --self-test plants a mutant for each rule in a scratch copy and exits 1 unless every mutant is caught.

EXIT 0 green, 1 a violation, 2 usage
"""
import json, os, re, shutil, sys, tempfile

DATA = "1_cicd/src/data/no-own-notify-guard.json"
SCOPE = [
    "ac_cloud-mail/app/src/main",
    "ac_cloud-mail/core",
    "ac_cloud-store/app/src/main",
    "ab_cloud-libs-shared/libs/updater/src/main",
    "ab_cloud-libs-shared/libs/appstore/src/main",
    "ab_cloud-libs-shared/libs/torrent/src/main",
    # #2156 Cloud C3 Webserver: the SuperApp hosts it (HostedServer) and shows its one card; the foreground service survives only as the
    # fallback for a phone without the SuperApp (allowlisted below, KeepAliveStarter starts it only then)
    "ac_cloud-c3-webserver/src-tauri/gen/android/app/src/main",
]
SKIP_DIRS = {".git", "build", ".gradle", "test", "androidTest", "testFixtures", "dist", "out", "node_modules"}
FG = {
    "startForeground": re.compile(r"\bstartForeground\s*\("),
    "startForegroundService": re.compile(r"\bstartForegroundService\s*\("),
    "setForeground": re.compile(r"\bsetForeground(?:Async)?\s*\("),
    "ForegroundInfo": re.compile(r"\bForegroundInfo\s*\("),
    "startKeepAlive": re.compile(r"\bstartKeepAlive\s*\("),
}
NOTIFY = {
    "notify": re.compile(r"\.notify\s*\("),
    "FleetNotify.post": re.compile(r"\bFleetNotify\.post\s*\("),
    "postBackgroundSummary": re.compile(r"\bpostBackgroundSummary\s*\("),
    "keepAliveNotification": re.compile(r"\bkeepAliveNotification\s*\("),
}
CHANNEL_DECL = [
    re.compile(r'SilentChannels\.ensure\(\s*\w+\s*,\s*"([^"]+)"\s*,[^,]+,\s*NotificationManager\.(IMPORTANCE_\w+)'),
    re.compile(r'NotificationChannel\(\s*"([^"]+)"\s*,[^,]+,\s*NotificationManager\.(IMPORTANCE_\w+)'),
]
HIDDEN = [re.compile(r"\bhiddenChannel\s*\("), re.compile(r"^\s*hidden\s*=\s*true\b")]


def strip_comments(src):
    out = []
    for line in src.splitlines():
        t = line.lstrip()
        if t.startswith(("//", "/*", "*")):
            out.append("")
            continue
        out.append(re.sub(r"(?<![:\"'])\s//\s.*$", "", line))
    return "\n".join(out)


def sources(root, base):
    top = os.path.join(root, base)
    for d, dirs, files in os.walk(top):
        dirs[:] = [x for x in dirs if x not in SKIP_DIRS]
        for f in files:
            if f.endswith((".kt", ".java")):
                p = os.path.join(d, f)
                yield os.path.relpath(p, root), p


def main_sources(root):
    for d, dirs, files in os.walk(root):
        dirs[:] = [x for x in dirs if x not in SKIP_DIRS and not x.startswith("z_archive") and x != "1_cicd"]
        if os.sep + "src" + os.sep + "main" not in d + os.sep:
            continue
        for f in files:
            if f.endswith((".kt", ".java")):
                p = os.path.join(d, f)
                yield os.path.relpath(p, root), p


def check(root):
    errs = []
    try:
        allow = json.load(open(os.path.join(root, DATA)))["allow"]
    except Exception as e:  # noqa: BLE001
        return [f"cannot read {DATA}: {e}"]
    used = {k: set() for k in allow}
    for base in SCOPE:
        for rel, p in sources(root, base):
            src = strip_comments(open(p, encoding="utf-8", errors="replace").read())
            ok = set(allow.get(rel, {}).get("calls", []))
            for name, rx in list(FG.items()) + list(NOTIFY.items()):
                for m in rx.finditer(src):
                    line = src.count("\n", 0, m.start()) + 1
                    if name in ok:
                        used[rel].add(name)
                        continue
                    rule = "N1" if name in FG else "N2"
                    errs.append(f"{rule} {rel}:{line}: {name}( -- Cloud Mail / Cloud Store post no notification of their own and run no "
                                f"foreground service (#2101); publish the SuperApp card (FleetNotify.publishCard) and use FleetHost")
    for rel, entry in allow.items():
        for c in entry.get("calls", []):
            if c not in used.get(rel, set()):
                errs.append(f"N4 {DATA}: '{rel}' no longer makes a {c}( call: remove the stale allowlist entry")
    seen = {}
    for rel, p in main_sources(root):
        src = strip_comments(open(p, encoding="utf-8", errors="replace").read())
        for rx in CHANNEL_DECL:
            for m in rx.finditer(src):
                seen.setdefault(m.group(1), set()).add((m.group(2), rel))
        if rel.endswith("FleetNotify.kt") and re.search(r"IMPORTANCE_NONE", src):
            errs.append(f"N3 {rel}: a FleetNotify channel at IMPORTANCE_NONE (Android raises it to LOW for a foreground service)")
        for rx in HIDDEN:
            for m in rx.finditer(src if not rx.pattern.startswith("^") else ""):
                errs.append(f"N5 {rel}: hiddenChannel( is retired (#2101)")
            if rx.pattern.startswith("^"):
                for i, line in enumerate(src.splitlines(), 1):
                    if rx.search(line) and "keepAlive" in src:
                        if re.search(r"keepAlive(Notification|Card)|backgroundSummary", src):
                            errs.append(f"N5 {rel}:{i}: `hidden = true` keep-alive is retired (#2101)")
    for cid, decls in seen.items():
        imps = {i for i, _ in decls}
        if len(imps) > 1:
            where = ", ".join(sorted(f"{r} ({i})" for i, r in decls))
            errs.append(f"N3 channel '{cid}' is declared with different importances: {where}. Android keeps an existing channel's "
                        f"importance: give the new importance a NEW id and delete the old one")
    return errs


def self_test(root):
    """Plant one mutant per rule in a scratch copy of SCOPE + the allowlist; every mutant must be caught."""
    failed = []
    mutants = [
        ("N1", "ac_cloud-mail/app/src/main/kotlin/app/sterna/push/PushService.kt", "\nfun planted(s: android.app.Service) { s.startForeground(1, null) }\n"),
        ("N2", "ab_cloud-libs-shared/libs/updater/src/main/java/com/diegonmarcos/superapp/updater/BatchForegroundService.kt", "\nfun planted(nm: android.app.NotificationManager) { nm.notify(1, null) }\n"),
        ("N2", "ac_cloud-store/app/src/main/java/com/diegonmarcos/cloudstore/TorrentService.kt", "\nfun planted(c: android.content.Context) = com.diegonmarcos.superapp.core.FleetNotify.post(c, 1, null)\n"),
        ("N3", "ac_cloud-store/app/src/main/java/com/diegonmarcos/cloudstore/Planted.kt", '\nval a = SilentChannels.ensure(ctx, "planted_ch", "x", NotificationManager.IMPORTANCE_LOW)\nval b = SilentChannels.ensure(ctx, "planted_ch", "x", NotificationManager.IMPORTANCE_MIN)\n'),
        ("N4", None, None),
    ]
    for rule, rel, code in mutants:
        tmp = tempfile.mkdtemp(prefix="no-own-notify-")
        try:
            for base in SCOPE + [os.path.dirname(DATA)]:
                s = os.path.join(root, base)
                if os.path.isdir(s):
                    shutil.copytree(s, os.path.join(tmp, base), ignore=shutil.ignore_patterns(*SKIP_DIRS))
            if rule == "N4":
                d = json.load(open(os.path.join(tmp, DATA)))
                d["allow"]["ac_cloud-store/app/src/main/java/com/diegonmarcos/cloudstore/App.kt"] = {"calls": ["notify"], "reason": "planted"}
                json.dump(d, open(os.path.join(tmp, DATA), "w"))
            else:
                p = os.path.join(tmp, rel)
                os.makedirs(os.path.dirname(p), exist_ok=True)
                with open(p, "a", encoding="utf-8") as f:
                    f.write(code)
            errs = check(tmp)
            if not any(e.startswith(rule) for e in errs):
                failed.append(f"mutant {rule} ({rel or 'stale allowlist'}) NOT caught")
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    return failed


def main(argv):
    root = os.path.abspath(argv[1] if len(argv) > 1 and not argv[1].startswith("--") else ".")
    if "--self-test" in argv:
        base = check(root)
        if base:
            print("\n".join(base)); print("no-own-notify-guard: the tree itself is red, fix it before the self-test"); return 1
        failed = self_test(root)
        if failed:
            print("\n".join(failed)); return 1
        print("no-own-notify-guard self-test: every planted mutant caught"); return 0
    errs = check(root)
    if errs:
        print("\n".join(errs)); print(f"no-own-notify-guard: {len(errs)} violation(s)"); return 1
    print("no-own-notify-guard: green"); return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
