# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-version-guard.py ───
#!/usr/bin/env python3
"""cloud-android-version-guard -- #2049: the APK about to be published carries the fleet version, and it goes UP.

THE FLEET VERSION RULE (1_cicd/src/data/version-floor.json::rule), one for every app and fork:
  minute       = max(floor - 3000000, ticks from 2026-01-01T00:00Z to the SOURCE commit time); a tick is rule.tick_seconds
                 (1: a commit time has one-second resolution; it was 60, and two commits of the same minute shared a code)
                 (FLEET_SOURCE_TIME 'yyyyMMdd.HHmmss' UTC, else COMMS_BUILD_TIMESTAMP, else the HEAD committer time)
  versionCode  = base + minute      base = build.json::android.version_code_base, else rule.code_base (3000000)
  versionName  = "<MAJOR>.<MINOR>.<minute>"  MAJOR.MINOR from build.json::android.version_name, then " (sha-<hex>)"
The managed apps carry it as the block cloud-android-versioncode-guard.py renders; the forks apply
1_cicd/src/gradle/fleet-version.gradle. Both are checked HERE, on the built bytes, which is what a phone sees.

  apk <app-dir> <tag> <asset> <apk>...
      Fails (exit 1) when an APK's versionName is undeclared (no semantic MAJOR.MINOR.PATCH), when its versionCode or
      versionName is not the rule's for this source commit, or when its versionCode is not greater than the one the
      release `<tag>` publishes as `<asset>` (read from the published APK itself). The same source commit rebuilt (the
      published `<asset>.source` names it) may publish an equal code. An app in rule.pending is held to "goes up" only,
      and the guard prints why it is not on the rule yet. No published asset yet = a first publish, which only has to
      be on the rule.
  manifest <apk>      print package, versionCode and versionName (the reader, for a human).

Reads the binary AndroidManifest.xml with no Android SDK tool, so it runs on any runner.
"""
import datetime, json, os, re, struct, subprocess, sys, tempfile, zipfile

DATA = "1_cicd/src/data/version-floor.json"
EPOCH = datetime.datetime(2026, 1, 1)
ATTR_VERSION_CODE, ATTR_VERSION_NAME = 0x0101021B, 0x0101021C
NAME = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?: \(sha-[0-9a-f]+\))?(?:-[\w.]+)?$")


# ── the binary XML reader: just enough for <manifest>'s attributes ────────────────────────────────────────────────
def _strings(buf, off):
    _, hsize, size, count, _styles, flags, start, _ = struct.unpack_from("<HHIIIIII", buf, off)
    utf8 = bool(flags & 0x100)
    offs = struct.unpack_from("<%dI" % count, buf, off + hsize)
    out = []
    for o in offs:
        p = off + start + o
        if utf8:
            n = buf[p]; p += 2 if n & 0x80 else 1          # utf-16 length, skipped
            n = buf[p]; m = n
            if n & 0x80:
                m = ((n & 0x7F) << 8) | buf[p + 1]; p += 2
            else:
                p += 1
            out.append(buf[p:p + m].decode("utf-8", "replace"))
        else:
            n = struct.unpack_from("<H", buf, p)[0]; p += 2
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", buf, p)[0]; p += 2
            out.append(buf[p:p + 2 * n].decode("utf-16-le", "replace"))
    return out, off + size


def manifest(buf):
    """package, versionCode, versionName of a binary AndroidManifest.xml."""
    if struct.unpack_from("<H", buf, 0)[0] != 0x0003:
        raise ValueError("not a binary XML document")
    off, strings, resmap = struct.unpack_from("<H", buf, 2)[0], [], []
    while off < len(buf):
        ctype, hsize, size = struct.unpack_from("<HHI", buf, off)
        if ctype == 0x0001:
            strings, _ = _strings(buf, off)
        elif ctype == 0x0180:
            resmap = list(struct.unpack_from("<%dI" % ((size - hsize) // 4), buf, off + hsize))
        elif ctype == 0x0102:
            name_i = struct.unpack_from("<I", buf, off + 20)[0]
            if strings[name_i] == "manifest":
                astart, asize, acount = struct.unpack_from("<HHH", buf, off + 24)
                got = {}
                for i in range(acount):
                    a = off + 16 + astart + i * asize
                    _ns, nm, raw, _vs, _r0, dtype, data = struct.unpack_from("<IIIHBBI", buf, a)
                    rid = resmap[nm] if nm < len(resmap) else 0
                    key = {ATTR_VERSION_CODE: "versionCode", ATTR_VERSION_NAME: "versionName"}.get(rid, strings[nm])
                    if dtype == 0x03 or (raw != 0xFFFFFFFF and dtype not in (0x10, 0x11)):
                        got[key] = strings[raw if raw != 0xFFFFFFFF else data]
                    else:
                        got[key] = data
                return got.get("package"), int(got.get("versionCode", 0)), got.get("versionName")
        off += size
    raise ValueError("no <manifest> element")


def read_apk(path):
    with zipfile.ZipFile(path) as z:
        return manifest(z.read("AndroidManifest.xml"))


# ── the rule ──────────────────────────────────────────────────────────────────────────────────────────────────────
def source_time(root):
    for k in ("FLEET_SOURCE_TIME", "COMMS_BUILD_TIMESTAMP"):
        v = os.environ.get(k, "")
        try:
            return datetime.datetime.strptime(v, "%Y%m%d.%H%M%S")
        except ValueError:
            pass
    ct = subprocess.run(["git", "-C", root, "show", "-s", "--format=%ct", "HEAD"], capture_output=True, text=True).stdout.strip()
    return datetime.datetime.fromtimestamp(int(ct), datetime.timezone.utc).replace(tzinfo=None)


def tick_seconds(cfg):
    """#2049 the rule's unit (rule.tick_seconds; 60 when undeclared, the first rule's minute)."""
    v = (cfg or {}).get("rule", {}).get("tick_seconds", 60)
    return int(v) if isinstance(v, int) and v > 0 else 60


def minute_of(t, floor, tick=60):
    """The rule's count (named minute for history) of [tick]-second units from 2026-01-01T00:00Z to [t], floored."""
    return max(floor - 3000000, int((t - EPOCH).total_seconds() // tick))


def declared(root, app):
    p = os.path.join(root, app, "build.json")
    a = (json.load(open(p)).get("android") or {}) if os.path.exists(p) else {}
    return a.get("version_name"), a.get("version_code_base")


def expected(cfg, name, base, minute):
    """(code, name prefix) the rule gives, or (None, why) when the version is undeclared."""
    m = re.match(r"^v?(\d+)(?:\.(\d+))?", str(name or ""))
    if not m:
        return None, "build.json::android.version_name is not declared (semantic MAJOR.MINOR[.PATCH])"
    return int(base or cfg["rule"]["code_base"]) + minute, "%s.%s.%d" % (m.group(1), m.group(2) or "0", minute)


def same_source(src, pub, head):
    """#2049 is the published build this very source commit? Its `.source` says so, or (when that file lags behind or belongs to
    the other ABI's job of the same run, e.g. Cloud Matrix's two ABIs publishing one asset name) the published versionName's own
    "(sha-<8 hex>)", which the rule stamps from the same commit."""
    if not head:
        return False
    if src and src == head:
        return True
    name = (pub[2] if pub else "") or ""
    m = re.search(r"\(sha-([0-9a-f]{7,40})\)", name)
    return bool(m) and head.startswith(m.group(1))


def judge(cfg, app, got, want, published, same_source):
    """Pure: the violations of one APK. got/published = (pkg, code, name) or None; want = (code, prefix) or (None, why)."""
    bad = []
    pending = app in cfg["rule"].get("pending", {})
    _pkg, code, name = got
    if not pending:
        if want[0] is None:
            bad.append(want[1])
        else:
            if not name or not NAME.match(name):
                bad.append("versionName %r is not a declared semantic version MAJOR.MINOR.PATCH" % name)
            elif not name.startswith(want[1] + " ") and name != want[1] and not name.startswith(want[1] + "-"):
                bad.append("versionName %r is not the rule's %r for this source commit" % (name, want[1]))
            if code != want[0]:
                bad.append("versionCode %d is not the rule's %d for this source commit" % (code, want[0]))
    if published is not None:
        pcode = published[1]
        if code < pcode or (code == pcode and not same_source):
            bad.append("versionCode %d is not greater than the published %d: Android would refuse or ignore the update" % (code, pcode))
    return bad


def gh(*a):
    # VERSION_GUARD_GH: a stand-in for the gh CLI (the test's stub); a missing gh reads as "release unreadable".
    try:
        return subprocess.run([os.environ.get("VERSION_GUARD_GH", "gh")] + list(a), capture_output=True, text=True)
    except OSError as e:
        return subprocess.CompletedProcess(a, 127, "", "gh unavailable: %s" % e)


def published(tag, asset, workdir):
    """(pkg, code, name) of the published asset and the commit its .source names, or (None, None) when none is published."""
    repo = os.environ.get("GITHUB_REPOSITORY", "diegonmarcos/cloudy-u-android")
    r = gh("release", "download", tag, "--repo", repo, "--pattern", asset, "--dir", workdir, "--clobber")
    if r.returncode != 0:
        if re.search(r"release not found|no assets match|not found", r.stderr, re.I):
            return None, None
        raise RuntimeError("could not read the published %s from %s: %s" % (asset, tag, r.stderr.strip()[:300]))
    src = None
    if gh("release", "download", tag, "--repo", repo, "--pattern", asset + ".source", "--dir", workdir, "--clobber").returncode == 0:
        lines = open(os.path.join(workdir, asset + ".source")).read().split("\n")
        src = lines[1].strip() if len(lines) > 1 else None
    return read_apk(os.path.join(workdir, asset)), src


def release_of(root, app):
    """The rolling tag and asset build.json declares, for a job whose gate names none (a literal name only)."""
    p = os.path.join(root, app, "build.json")
    g = ((json.load(open(p)).get("release") or {}).get("gh_release") or {}) if os.path.exists(p) else {}
    name = g.get("asset_name") or ""
    return g.get("rolling_tag") or "latest", ("" if "{" in name else name)


def apk(root, app, tag, asset, apks):
    cfg = json.load(open(os.path.join(root, DATA)))
    if not tag or not asset:
        t, a = release_of(root, app)
        tag, asset = tag or t, asset or a
    name, base = declared(root, app)
    minute = minute_of(source_time(root), cfg["floor"], tick_seconds(cfg))
    want = expected(cfg, name, base, minute)
    pending = cfg["rule"].get("pending", {}).get(app)
    with tempfile.TemporaryDirectory() as w:
        try:
            pub, src = published(tag, asset, w) if tag and asset else (None, None)
        except RuntimeError as e:
            print("::warning::%s; the goes-up half is not checked this run" % e)
            pub, src = None, None
    head = os.environ.get("GITHUB_SHA", subprocess.run(["git", "-C", root, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip())
    same = same_source(src, pub, head)
    bad = []
    for p in apks:
        got = read_apk(p)
        print("[version-guard] %s: %s code %d name %r | rule: code %s name %s | published %s: %s" % (
            app, os.path.basename(p), got[1], got[2], want[0], want[1], asset or "-",
            "none" if pub is None else "code %d name %r" % (pub[1], pub[2])))
        if pending:
            print("[version-guard] %s is in rule.pending (%s): held to goes-up only" % (app, pending))
        bad += ["%s: %s" % (os.path.basename(p), b) for b in judge(cfg, app, got, want, pub, same)]
    for b in bad:
        print("::error::[version-guard] %s %s" % (app, b))
    print("fleet version guard: %s" % ("HELD" if not bad else "%d violation(s)" % len(bad)))
    return 1 if bad else 0


def main(a):
    root = "."
    if a[:1] == ["--root"]:
        root, a = a[1], a[2:]
    if a[:1] == ["apk"] and len(a) >= 5:
        return apk(root, a[1].rstrip("/"), a[2], a[3], a[4:])
    if a[:1] == ["manifest"] and len(a) == 2:
        print("package=%s versionCode=%d versionName=%s" % read_apk(a[1]))
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
