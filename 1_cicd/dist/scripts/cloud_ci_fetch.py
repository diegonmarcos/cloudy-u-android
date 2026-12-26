# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud_ci_fetch.py ───
#!/usr/bin/env python3
"""cloud_ci_fetch -- #2443: the one way a CI step reads a file over HTTPS from GitHub or jsDelivr.

  cloud_ci_fetch.py URL [-o OUT] [-H 'Name: value']...   print (or write) the body; exit 44 on HTTP 404, 1 on any other failure
  cloud_ci_fetch.py guard [--root DIR] [--repo NAME]     exit 1 when a CI file fetches such a URL itself
  cloud_ci_fetch.py --selftest                           mutants of both (no network)

A 5xx, a 429, a dropped connection, a short or empty body, or unparsable JSON from a *.json address is tried TRIES times with a
doubling pause (about a minute in all), then fails naming the URL. Any other status fails at once. api.github.com gets the token
of GH_TOKEN / GITHUB_TOKEN / `gh auth token`; no other host ever sees it.
#2450 the same applies to any host. `guard` also counts, per CI file, the lines that call urlopen, curl or wget on any host
themselves; ci-fetch-baseline.json (beside this file in a mirror, in ../data at the source) holds the count each file may still
have. A new call is red, and so is a baseline above what the file has: it only shrinks. `baseline` prints the current counts.
Source: cloudy-u-android 1_cicd/src/scripts; the other repos carry a copy (cloud-android-lint-mirror.py sync).
"""
import http.client, json, os, re, subprocess, sys, time, urllib.error, urllib.request

TRIES, PAUSE = 5, 4   # 4 + 8 + 16 + 32 = 60 s


class FetchError(SystemExit):
    def __init__(self, url, why, code=None):
        super().__init__("cloud_ci_fetch: could not fetch %s: %s" % (url, why))
        self.url, self.code = url, code


def _token():
    t = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    if t:
        return t
    try:
        return subprocess.run(["gh", "auth", "token"], capture_output=True, text=True, timeout=30).stdout.strip()
    except (OSError, subprocess.SubprocessError):
        return ""


def ci_fetch(url, headers=None, timeout=60, tries=TRIES, opener=urllib.request.urlopen, sleep=time.sleep):
    """The body of `url` as bytes; raises FetchError (a SystemExit, so an uncaught one fails the step with its message)."""
    headers = dict({"User-Agent": "cloud-ci-fetch"}, **(headers or {}))
    auth = headers.pop("Authorization", None)
    req = urllib.request.Request(url, headers=headers)
    if auth:
        req.add_unredirected_header("Authorization", auth)   # never replayed to the host a redirect names
    if url.startswith("https://api.github.com/") and not req.has_header("Authorization"):
        tok = _token()
        if tok:
            req.add_unredirected_header("Authorization", "Bearer " + tok)
    why = code = None
    for i in range(tries):
        if i:
            print("cloud_ci_fetch: %s: %s, retry %d/%d" % (url, why, i, tries - 1), file=sys.stderr)
            sleep(PAUSE * 2 ** (i - 1))
        try:
            with opener(req, timeout=timeout) as r:
                body = r.read()
                want = getattr(r, "headers", {}).get("Content-Length")
            if not body:
                why = "empty body"
            elif want and int(want) != len(body):
                why = "short body (%d of %s bytes)" % (len(body), want)
            else:
                if url.split("?")[0].endswith(".json"):
                    json.loads(body)
                return body
        except urllib.error.HTTPError as e:
            why, code = "HTTP %s %s" % (e.code, e.reason), e.code
            if e.code != 429 and e.code < 500:
                raise FetchError(url, why, code)
        except ValueError as e:
            why = "not JSON (%s)" % e
        except (OSError, http.client.HTTPException) as e:
            why = str(e) or type(e).__name__
    raise FetchError(url, "%s after %d tries" % (why, tries), code)


# ── guard ────────────────────────────────────────────────────────────────────────────────────────────────────────────
HOST = re.compile(r"raw\.githubusercontent\.com|cdn\.jsdelivr\.net")
CONTENTS = re.compile(r"""\bgh\b.{0,120}repos/[^ '"`]+/contents\b""")
SHELL_GET = re.compile(r"\b(curl|wget)\b")
CODE_GET = re.compile(r"\burlopen\b|\burlretrieve\b|(?<![\w.])fetch\(\s*[`'\"h$uU]|\bawait fetch\(|\bhttps?\.get\(|\bfetchurl\b")
ASSIGN = re.compile(r"^\s*(export\s+|local\s+)?\w+=")
EXT = (".sh", ".py", ".mjs", ".js", ".yml", ".yaml", ".test.ts")
CI_DIRS = {".github", "test", "tests", "scripts", "tools", "data", "rootfs", "fetchers", "derive", "ops", "_shared"}
SKIP_DIRS = {"z_archive", "dist", "vendor", "node_modules", ".yarn", "blocksuite", "web"}
# Hand-run tools whose fetch path no workflow runs: path -> why. A tool that joins CI leaves this list.
ALLOW = {p: "hand-run generator or check; no workflow runs its fetch" for p in (
    "ab_cloud-libs-shared/libs/cad-core/test/render/render-verify.mjs",
    "ab_cloud-libs-shared/libs/ui-icons/tools/filled-wasm.py",
    "ac_cloud-canvas/tools/vendor-board.py",
    "ac_cloud-matrix/tools/check/check_code_quality.sh",
    "ac_cloud-me/data/regen-proj-readme-trio.py",
    "ac_cloud-media-center/data/regen.py",
    "ac_cloud-nav/tools/geo/gen.mjs",
    "a_Portals/cloud-superapp/scripts/gen-nav.mjs",
    "a_Portals/cloud-web/scripts/fetch-wasm.sh",
)}
ALLOW["db_my-browser-qute/src/browser/scripts/dev/update_3rdparty.py"] = "vendored upstream qutebrowser; its release build passes ace=False, fancy_dmg=False"


def scanned(rel):
    parts = rel.split("/")
    name, dirs = parts[-1], set(parts[:-1])
    if not name.endswith(EXT) or name == "cloud_ci_fetch.py" or (dirs & SKIP_DIRS and parts[0] != ".github"):
        return False
    return bool(dirs & CI_DIRS or name.startswith(("test-", "test_", "gen-", "gen_")) or rel.startswith("1_cicd/src/"))


def findings(text):
    text = re.sub(r"\\\n\s*", " ", text)   # a continued shell command is one line
    code = [l for l in text.splitlines() if not l.lstrip().startswith(("#", "//", "*", "/*"))]
    hosts = [l for l in code if HOST.search(l) and "cloud_ci_fetch" not in l]
    wrapper = any(SHELL_GET.search(l) and re.search(r"\$\{?[1@]", l) for l in code)   # a function that curls its argument
    for h in hosts:
        if (wrapper or SHELL_GET.search(h) or any(CODE_GET.search(l) for l in code)
                or (ASSIGN.search(h) and any(SHELL_GET.search(l) and "$" in l for l in code))):
            return h.strip()
    return next((l.strip() for l in code if CONTENTS.search(l)), None)


OWN_GET = re.compile(r"""\burlopen\(|\burlretrieve\(|\b(?:curl|wget)\s+(?:-|["']?(?:https?:|\$))|new URL\([^)]*\)\.(?:openConnection|openStream|withInputStream)""")
NOT_A_GET = re.compile(r"cloud_ci_fetch|localhost|127\.0\.0\.1|10\.0\.2\.2|-X ?(?:POST|PUT|PATCH|DELETE)|%\{http_code\}")


def own_gets(text):
    """How many lines of `text` download by themselves, on whatever host."""
    text = re.sub(r"\\\n\s*", " ", text)
    return sum(1 for l in text.splitlines() if OWN_GET.search(l) and not NOT_A_GET.search(l) and not l.lstrip().startswith(("#", "//", "*", "/*")))


def any_host_scanned(rel):
    parts = rel.split("/")
    name = parts[-1]
    if {"z_archive", "dist", "vendor", "node_modules"} & set(parts) or name == "cloud_ci_fetch.py":
        return False
    return scanned(rel) or name == "build.sh" or name.endswith((".gradle", ".gradle.kts"))


def over_baseline(counts, baseline):
    """The complaints: a file above its baseline has a new download of its own; one below it must lower the baseline."""
    out = []
    for rel in sorted(set(counts) | set(baseline)):
        n, was = counts.get(rel, 0), baseline.get(rel, 0)
        if n > was:
            out.append("%s: %d own urlopen/curl/wget line(s), baseline %d (use cloud_ci_fetch.py)" % (rel, n, was))
        elif n < was:
            out.append("%s: baseline %d but only %d left, lower it (it only shrinks)" % (rel, was, n))
    return out


def tracked(root):
    files = subprocess.run(["git", "-C", root, "ls-files", "-z"], capture_output=True, check=True).stdout.decode().split("\0")
    return [f for f in files if f and os.path.isfile(os.path.join(root, f)) and not os.path.islink(os.path.join(root, f))]


def own_counts(root):
    counts = {}
    for rel in tracked(root):
        if any_host_scanned(rel):
            n = own_gets(open(os.path.join(root, rel), encoding="utf-8", errors="replace").read())
            if n:
                counts[rel] = n
    return counts


def load_baseline():
    here = os.path.dirname(os.path.abspath(__file__))
    for p in (os.path.join(here, "ci-fetch-baseline.json"), os.path.join(here, "..", "data", "ci-fetch-baseline.json")):
        if os.path.isfile(p):
            d = json.load(open(p))
            return d.get("files", {})
    return {}


def guard(root):
    files = tracked(root)
    bad = []
    for rel in files:
        path = os.path.join(root, rel)
        if rel in ALLOW or not scanned(rel) or not os.path.isfile(path):
            continue
        hit = findings(open(path, encoding="utf-8", errors="replace").read())
        if hit:
            bad.append("%s: %s" % (rel, hit[:160]))
    for b in bad:
        print("FAIL direct fetch (use cloud_ci_fetch.py): " + b)
    print("cloud_ci_fetch guard: %d file(s) fetch directly" % len(bad))
    over = over_baseline(own_counts(root), load_baseline())
    for o in over:
        print("FAIL own download: " + o)
    print("cloud_ci_fetch guard: %d file(s) off the any-host baseline" % len(over))
    return 1 if bad or over else 0


# ── mutants ──────────────────────────────────────────────────────────────────────────────────────────────────────────
def selftest():
    import io

    class R(io.BytesIO):
        def __init__(self, b, n=None):
            super().__init__(b)
            self.headers = {} if n is None else {"Content-Length": str(n)}

    def run(answers, url="https://x/a.json", **kw):
        seen = []

        def opener(req, timeout):
            seen.append(req)
            a = answers[min(len(seen), len(answers)) - 1]
            if isinstance(a, int):
                raise urllib.error.HTTPError(url, a, "Backend.max_conn reached", {}, None)
            return a
        try:
            return ci_fetch(url, opener=opener, sleep=lambda s: None, **kw), len(seen), None, seen
        except FetchError as e:
            return None, len(seen), e, seen
    red = []

    def check(name, ok):
        print("  %s %s" % ("PASS" if ok else "FAIL", name))
        ok or red.append(name)
    b, n, _, _ = run([503, 429, R(b"{}")])
    check("503 and 429 are retried, then the body is returned", b == b"{}" and n == 3)
    _, n, e, _ = run([503])
    check("a permanent 503 fails after the last try, naming the URL", n == TRIES and e is not None and "https://x/a.json" in str(e) and "503" in str(e))
    _, n, e, _ = run([404])
    check("a 404 fails at once", n == 1 and e.code == 404)
    for name, bad in (("an empty body", R(b"")), ("a short body", R(b"{}", 9)), ("a non-JSON body", R(b"<html>"))):
        _, n, e, _ = run([bad], tries=1)
        check(name + " is refused", e is not None)
    os.environ["GH_TOKEN"] = "t"
    _, _, _, seen = run([R(b"{}")], url="https://raw.githubusercontent.com/a.json")
    check("the token is not sent to the raw host", not seen[0].has_header("Authorization"))
    for name, text in (("curl of the raw host", "curl -fsSL https://raw.githubusercontent.com/o/r/main/f\n"),
                       ("urlopen of a URL variable", 'U = "https://raw.githubusercontent.com/o/r/main/f"\nurllib.request.urlopen(U)\n'),
                       ("node fetch of jsDelivr", "const r = await fetch(`https://cdn.jsdelivr.net/npm/x`);\n"),
                       ("gh api contents", "gh api repos/o/r/contents/f\n"),
                       ("gh api contents listing", "gh api repos/${REPO}/contents${rel}?ref=main\n"),
                       ("curl of a URL variable", 'url="https://raw.githubusercontent.com/o/r/main/f"\ncurl -fsSL "$url"\n'),
                       ("a curl wrapper function", 'get() { curl -fsSL "$1" -o "$2"; }\nget https://raw.githubusercontent.com/o/r/main/f f\n'),
                       ("curl continued over two lines", "curl -fsSL \\\n  https://raw.githubusercontent.com/o/r/main/f\n")):
        check("mutant '%s' is red" % name, findings(text) is not None)
    check("the helper call is green", findings('python3 cloud_ci_fetch.py "https://raw.githubusercontent.com/o/r/main/f" -o f\n') is None)
    check("the helper beside an unrelated curl is green", findings('curl -fsSL "$x"\npython3 cloud_ci_fetch.py \\\n  https://raw.githubusercontent.com/o/r/main/f -o f\n') is None)
    check("an asserted URL without a fetch is green", findings('assert u.startswith("https://raw.githubusercontent.com/")\n') is None)
    check("CI files are scanned", all(map(scanned, (".github/workflows/a.yml", "app/test/test-a.sh", "scripts/a.mjs", "app/data/gen_a.py"))))
    b, n, _, _ = run([503, R(b"x")], url="https://acode.example/libaxs.so")
    check("any host: a 503 then 200 passes", b == b"x" and n == 2)
    _, n, e, _ = run([503], url="https://acode.example/libaxs.so")
    check("any host: five 503s fail naming the URL", n == 5 and "acode.example/libaxs.so" in str(e))
    _, _, _, seen = run([R(b"x")], url="https://ghcr.io/v2/b", headers={"Authorization": "Bearer p"})
    check("a passed Authorization header is not replayed on a redirect", "Authorization" in seen[0].unredirected_hdrs and "Authorization" not in seen[0].headers)
    new = own_gets('data = urllib.request.urlopen("https://acode.example/a").read()\n')
    check("mutant 'a new bare urlopen in a Ship script' is red", over_baseline({"app/tools/fetch.py": new}, {}) != [])
    check("mutant 'a second curl in a baselined file' is red", over_baseline({"a.sh": own_gets("curl -fsSL $u\ncurl -o f https://x/y\n")}, {"a.sh": 1}) != [])
    check("a baseline above the file is red (it only shrinks)", over_baseline({}, {"a.sh": 1}) != [])
    check("a POST, a status probe and the helper are not downloads", own_gets('curl -X POST $u\ncurl -s -w "%{http_code}" $u\npython3 cloud_ci_fetch.py $u\n') == 0)
    return 1 if red else 0


def main(a):
    if not a:
        print(__doc__)
        return 2
    if a[0] == "--selftest":
        return selftest()
    if a[0] == "guard":
        return guard(a[a.index("--root") + 1] if "--root" in a else ".")
    if a[0] == "baseline":
        print(json.dumps({"files": own_counts(a[a.index("--root") + 1] if "--root" in a else ".")}, indent=1, sort_keys=True))
        return 0
    out, headers, url, it = None, {}, None, iter(a)
    for x in it:
        if x == "-o":
            out = next(it)
        elif x == "-H":
            k, v = next(it).split(":", 1)
            headers[k.strip()] = v.strip()
        else:
            url = x
    try:
        body = ci_fetch(url, headers)
    except FetchError as e:
        print(e, file=sys.stderr)
        return 44 if e.code == 404 else 1
    if out:
        with open(out, "wb") as f:
            f.write(body)
    else:
        sys.stdout.buffer.write(body)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
