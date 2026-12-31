# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-wasm-public.py ───
#!/usr/bin/env python3
"""cloud-android-wasm-public -- a public web bundle (Cloud-<App>.wasm.zip) carries no fleet address and nothing fleet-private.

  cloud-android-wasm-public.py scrub <dist>               rewrite fleet mesh names and private addresses, byte for byte the same length
  cloud-android-wasm-public.py check <dist> [--root DIR]  exit 1 when the bundle still carries one, or anything fleet-private-derived

Every encoding a Kotlin/Wasm bundle stores a string in is read: plain bytes (js, json, resources), UTF-16LE (wasm string literals) and
base64 runs of either (baked declarations). A gzip-packed file (fleet-web.gradle's docs.bin) is unpacked first, rewritten and packed again.

  P1  a fleet mesh name (anything under the mesh zone)
  P2  a private fleet address (10/8, 100.64/10); network addresses ending .0 are range literals and are left alone
  P3  a Configs declaration with data stores, permission labels / kinds or backend mesh URLs (fleet-configs.gradle must not bake them for web)
  P4  a string of the materialised fleet-private-data/*.json that no tracked file of this public repository holds

check fails closed when the private datasets are not there to compare with. Findings name the rule, the file and a count, never a value.
"""
import base64, binascii, glob, gzip, json, os, re, subprocess, sys

ZONE = "mesh.diegonmarcos.com"
STAND_IN = "redacted-mesh.invalid"
assert len(ZONE) == len(STAND_IN)
MIN_PRIVATE = 16
OCT = r"(?:25[0-5]|2[0-4]\d|1?\d?\d)"
IP = r"(?:10\.%s|100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7]))\.%s\.(?!0(?!\d))%s" % (OCT, OCT, OCT)
IP8 = re.compile((r"(?<![\d.])" + IP + r"(?![\d.])").encode())
# the same expression over UTF-16LE: every character is followed by a zero byte
IP16 = re.compile((r"(?<![\d.]\x00)(?:1\x000\x00\.\x00%(o)s|1\x000\x000\x00\.\x00(?:6\x00[4-9]|[7-9]\x00\d|1\x00[01]\x00\d|1\x002\x00[0-7])\x00)"
                   r"\.\x00%(o)s\.\x00(?!0\x00(?!\d\x00))%(o)s(?![\d.]\x00)"
                   % {"o": r"(?:2\x005\x00[0-5]\x00|2\x00[0-4]\x00\d\x00|(?:1\x00)?(?:\d\x00)?\d\x00)"}).encode())
ZONE8 = re.compile(re.escape(ZONE).encode(), re.I)
ZONE16 = re.compile(re.escape(ZONE.encode("utf-16le")), re.I)
B64_8 = re.compile(rb"[A-Za-z0-9+/]{24,}={0,2}")
B64_16 = re.compile(rb"(?:[A-Za-z0-9+/]\x00){24,}(?:=\x00){0,2}")


def files(dist):
    for r, _, fs in os.walk(dist):
        for f in sorted(fs):
            yield os.path.join(r, f)


def read(path):
    """(packed, content): a gzip file is judged and rewritten by what it unpacks to."""
    data = open(path, "rb").read()
    packed = data[:2] == b"\x1f\x8b"
    return packed, gzip.decompress(data) if packed else data


def decoded(run):
    """(offset, bytes) of the base64 text in [run] that decodes to readable text; the run may start inside a neighbouring literal."""
    pad = len(run) - len(run.rstrip(b"="))
    for off in range(4):
        body = run[off:]
        body = body[:len(body) // 4 * 4] if not pad else body
        try:
            raw = base64.b64decode(body, validate=True)
        except (binascii.Error, ValueError):
            continue
        head = raw[:64]
        if head and sum(32 <= c < 127 or c in (9, 10, 13) for c in head) >= len(head) * 0.9:
            yield off, raw


def _address(m, seen, wide):
    """A unique stand-in of the same shape and length (first digit 0: never a private address)."""
    text = m.group().decode("utf-16le" if wide else "ascii")
    if text not in seen:
        digits = "0" + str(len(seen) + 1).zfill(sum(c.isdigit() for c in text) - 1)
        it = iter(digits)
        seen[text] = "".join(next(it) if c.isdigit() else c for c in text)
    return seen[text].encode("utf-16le" if wide else "ascii")


def redact(data, seen):
    data = ZONE8.sub(STAND_IN.encode(), data)
    data = ZONE16.sub(STAND_IN.encode("utf-16le"), data)
    data = IP8.sub(lambda m: _address(m, seen, False), data)
    return IP16.sub(lambda m: _address(m, seen, True), data)


def redact_b64(data, seen):
    for pattern, wide in ((B64_8, False), (B64_16, True)):
        def sub(m):
            run = m.group()[::2] if wide else m.group()
            for off, raw in decoded(run):
                new = redact(raw, seen)
                if new != raw:
                    enc = base64.b64encode(new)
                    run = run[:off] + enc + run[off + len(enc):]
                    return run.decode().encode("utf-16le") if wide else run
            return m.group()
        data = pattern.sub(sub, data)
    return data


def scrub(dist):
    seen, changed = {}, 0
    for f in files(dist):
        packed, old = read(f)
        new = redact_b64(redact(old, seen), seen)
        assert len(new) == len(old), f
        if new != old:
            open(f, "wb").write(gzip.compress(new, 9, mtime=0) if packed else new)
            changed += 1
    print("wasm-public: rewrote fleet addresses in %d file(s)" % changed)


def views(data):
    yield data
    for off in (0, 1):
        yield data[off:off + (len(data) - off) // 2 * 2].decode("utf-16le", "replace").encode("utf-8", "replace")
    for pattern, wide in ((B64_8, False), (B64_16, True)):
        for m in pattern.finditer(data):
            for _, raw in decoded(m.group()[::2] if wide else m.group()):
                yield raw


def configs_findings(view):
    if b'"cache_stores"' not in view or b'"bgnet_jobs"' not in view:
        return []
    text, about = view.decode("utf-8", "replace"), []
    for m in re.finditer(r'"about"\s*:\s*(?=\{)', text):
        try:
            about.append(json.JSONDecoder().raw_decode(text, m.end())[0])
        except ValueError:
            return ["a Configs declaration that cannot be read"]
    about = {k: [x for a in about for x in a.get(k) or []] for k in ("stores", "perms", "backends")}
    out = []
    if about.get("stores"):
        out.append("data stores")
    if any(p.get("label") != p.get("id") or p.get("kind") for p in about.get("perms") or []):
        out.append("permission labels or kinds")
    if any(b.get("mesh") for b in about.get("backends") or []):
        out.append("backend mesh URLs")
    return out


def strings(node):
    if isinstance(node, dict):
        for k, v in node.items():
            yield k
            yield from strings(v)
    elif isinstance(node, list):
        for v in node:
            yield from strings(v)
    elif isinstance(node, str):
        yield node


def forms(s):
    return {s, json.dumps(s)[1:-1], json.dumps(s, ensure_ascii=False)[1:-1]}


def private_strings(root):
    found = sorted(glob.glob(os.path.join(root, "fleet-private-data", "*.json")))
    if not found:
        raise SystemExit("wasm-public: P4 cannot be checked, fleet-private-data/ holds no dataset (run the fleet-private action first)")
    out = set()
    for f in found:
        out |= {s for s in strings(json.load(open(f, encoding="utf-8"))) if len(s) >= MIN_PRIVATE and "\n" not in s}
    return out


def public_among(root, candidates):
    """The candidates some tracked file holds: those are public already, whatever also names them privately."""
    names = subprocess.run(["git", "-C", root, "ls-files", "-z"], capture_output=True, check=True).stdout.split(b"\0")
    left = {s: [f.encode() for f in forms(s)] for s in candidates}
    public = set()
    for name in names:
        if not left:
            break
        if not name or name.startswith((b"z_archive/", b"fleet-private-data/")):
            continue
        try:
            data = open(os.path.join(root.encode(), name), "rb").read()
        except OSError:
            continue
        hit = [s for s, fs in left.items() if any(f in data for f in fs)]
        for s in hit:
            public.add(s)
            del left[s]
    return public


def check(dist, root):
    private = private_strings(root)
    needle = {f.encode(): s for s in private for f in forms(s)}
    bad, hits, total = [], {}, 0
    for f in files(dist):
        total += 1
        name = os.path.relpath(f, dist)
        zone, ips, conf, here = set(), set(), set(), set()
        for v in views(read(f)[1]):
            zone.update(m.start() for m in ZONE8.finditer(v))
            ips.update(IP8.findall(v))
            conf.update(configs_findings(v))
            here.update(s for n, s in needle.items() if n in v)
        if zone:
            bad.append("P1 %s: %d fleet mesh name(s)" % (name, len(zone)))
        if ips:
            bad.append("P2 %s: %d private fleet address(es)" % (name, len(ips)))
        bad += ["P3 %s: the Configs declaration carries %s" % (name, c) for c in sorted(conf)]
        for s in here:
            hits.setdefault(s, name)
    if not total:
        bad.append("the dist %s holds no file" % dist)
    only = set(hits) - public_among(root, set(hits))
    for name in sorted({hits[s] for s in only}):
        bad.append("P4 %s: %d string(s) only the fleet-private datasets hold" % (name, sum(hits[s] == name for s in only)))
    for b in bad:
        print("::error::wasm-public " + b)
    if not bad:
        print("wasm-public: %d file(s) clean" % total)
    return 1 if bad else 0


if __name__ == "__main__":
    args = sys.argv[1:]
    root = "."
    if "--root" in args:
        i = args.index("--root")
        root = args[i + 1]
        del args[i:i + 2]
    if len(args) != 2 or args[0] not in ("scrub", "check") or not os.path.isdir(args[1]):
        print(__doc__)
        sys.exit(2)
    if args[0] == "scrub":
        scrub(args[1])
    else:
        sys.exit(check(args[1], root))
