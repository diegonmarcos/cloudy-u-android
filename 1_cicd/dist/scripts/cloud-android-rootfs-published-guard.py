# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-rootfs-published-guard.py ───
#!/usr/bin/env python3
"""#786 -- the rootfs library ON THE RELEASE is the one the fleet row names, and the verified one.

Usage: cloud-android-rootfs-published-guard.py <app_dir> <variant> [--verified-sha256 FILE | --no-verified-tree] [--probe-mirror]

--probe-mirror: download the live companion into a temp dir exactly as the ship's mirror step does (marked .mirrored), judge it
like a mirrored lib, publish nothing (CI proof of the mirror path against the real release).

--no-verified-tree: this app has no rootfs job whose tree the lib must carry (Cloud Nix-on-Droid: its bootstrap is the #618 artifact, built by
build-nixdroid-bootstrap.yml and sha256-gated inside the lib); check 2 then compares the lib with the release only.

A phone reported #771's rootfs "not in the published lib" while CI said the tree had been
verified 16/16 and the fleet row had moved. Every link of that chain was green on its own and
nothing compared the ends: the bytes a phone downloads against the row the Store reads and the
tree verify-rootfs.sh ran. (The release was in fact right; the phone held an older install.
The chain is still unguarded, so this closes it.) Red unless:

  1. the LIVE release asset's assets/rootfs-lib.json "version" == the version_name the fleet row
     is DERIVED to carry from this checkout: the content address computed by the regen's own
     resolution (cloud-android-fleet-manifest-guard.py rootfs_libs, the function
     aa_cloud-superapp/data/regen.sh --emit-rootfs-libs writes the row from). Runs on EVERY run,
     gate-skipped or not, so a manifest that moved while the asset did not -- or the reverse --
     is red on the run that would leave it so.
     #2217: it used to read the COMMITTED row. A push that moves a rootfs input is shipped from
     its own commit, and the row is only rewritten by the generated-up-to-date regen commit that
     lands after it ([skip ci]), so the ship that published the right lib compared it with the
     pre-regen row and went red on every rootfs-input push (Terminal 51212956911: live
     4e13d17a6bd3, checkout row d1da227093cb). The committed row lagging its sources is the
     regen's job (generated-up-to-date.yml) and the fleet-manifest guard's; it is printed here,
     never judged.
  2. when this run built the lib (<app_dir>/dist/<asset> exists): the live asset's manifest is
     byte-for-byte the built one, the release's .sha256 sidecar is the built APK's sha256, and
     its payload sha256 is the --verified-sha256 the rootfs job's tester ran against.

Only rootfs-lib.json is read from the live asset, through HTTP range requests: the APK is
~450-620 MB and its zip central directory says where that one entry is.

Every name comes from data: <app_dir>/fleet-lib.json (module, companion), build.json
release.companions[] (asset per variant), aa_cloud-superapp/data/constellation-fleet.json (row).
"""
import hashlib
import importlib.util
import io
import json
import os
import sys
import urllib.request
import zipfile

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
FLEET = "aa_cloud-superapp/data/constellation-fleet.json"
MANIFEST_ENTRY = "assets/rootfs-lib.json"


class RemoteFile(io.RawIOBase):
    """A seekable read-only view of a URL, one Range request per read -- enough for ZipFile."""

    def __init__(self, url):
        req = urllib.request.Request(url, method="HEAD")
        with urllib.request.urlopen(req, timeout=60) as r:
            self.url = r.geturl()  # the signed object URL, so later reads skip the redirect
            self.size = int(r.headers["Content-Length"])
        self.pos = 0

    def readable(self):
        return True

    def seekable(self):
        return True

    def tell(self):
        return self.pos

    def seek(self, offset, whence=0):
        self.pos = {0: offset, 1: self.pos + offset, 2: self.size + offset}[whence]
        return self.pos

    def readinto(self, buf):
        if self.pos >= self.size or len(buf) == 0:
            return 0
        end = min(self.pos + len(buf), self.size) - 1
        req = urllib.request.Request(self.url, headers={"Range": "bytes=%d-%d" % (self.pos, end)})
        with urllib.request.urlopen(req, timeout=60) as r:
            if r.status != 206:
                raise IOError("%s answered %d to a Range request" % (self.url, r.status))
            data = r.read()
        buf[:len(data)] = data
        self.pos += len(data)
        return len(data)


def manifest(fileobj):
    with zipfile.ZipFile(fileobj) as z:
        return json.loads(z.read(MANIFEST_ENTRY))


def fetch_text(url):
    with urllib.request.urlopen(url, timeout=60) as r:
        return r.read().decode().strip()


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def load(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return json.load(f)


# The regen's own resolution, loaded from the copy beside this file (src next to src, dist next to dist), never re-derived here:
# two derivations of one content address are how a row and its lib come to disagree.
FLEET_MANIFEST_GUARD = "cloud-android-fleet-manifest-guard.py"


def derived_version(root, row_id):
    """(version_name, problems): what aa_cloud-superapp/data/regen.sh writes into row_id from the sources of `root`."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), FLEET_MANIFEST_GUARD)
    spec = importlib.util.spec_from_file_location("fleet_manifest_guard", path)
    fmg = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(fmg)
    rows, problems = fmg.rootfs_libs(root)
    if problems:
        return None, problems
    row = next((r for r in rows if r.get("id") == row_id), None)
    if row is None:
        return None, ["the regen's resolution (%s rootfs_libs) derives no row %s" % (FLEET_MANIFEST_GUARD, row_id)]
    return row.get("version_name"), []


def row_failures(live, asset, row_id, committed_row, root=ROOT):
    """Check 1: the live asset's version against the version the regen derives for the row from this checkout."""
    expected, problems = derived_version(root, row_id)
    print("row    %s derived version_name=%s (committed %s%s)" % (
        row_id, expected, committed_row["version_name"],
        "" if expected in (None, committed_row["version_name"]) else ", the regen commit after this push moves it"))
    if problems:
        return ["the fleet row %s cannot be derived: %s" % (row_id, "; ".join(problems))]
    if live.get("version") != expected:
        return ["the published %s is version %s, the fleet row %s is derived as %s: phones are told "
                "one rootfs and handed another" % (asset, live.get("version"), row_id, expected)]
    return []


MIRROR_MARKER = ".mirrored"


def judge_built(local, live, digest, sidecar, verified, mirrored, asset, tree_verified=True):
    """The failures of a lib APK sitting in dist/. Built by this run: it must be what the release serves AND carry the payload the
    rootfs job verified. MIRRORED (the ship step that publishes the GHCR package downloaded the already released asset because its
    inputs did not move, and marked it <asset>.mirrored): those bytes were built by an EARLIER run, so this run's verified digest is
    not theirs (a rootfs tree is not reproducible byte for byte); compare like with like instead, the mirrored bytes against the
    release's own sidecar and manifest, and the payload the APK embeds against the one the release manifest declares."""
    failures = []
    if local != live:
        failures.append("this run %s %s but the release serves %s" % ("mirrored" if mirrored else "built", json.dumps(local), json.dumps(live)))
    if sidecar != digest:
        failures.append("the release's %s.sha256 is %s, the APK this run %s is %s" % (asset, sidecar, "mirrored" if mirrored else "built", digest))
    if mirrored:
        if not local.get("sha256") or local.get("sha256") != live.get("sha256"):
            failures.append("the mirrored APK embeds payload %s, the release declares %s" % (local.get("sha256"), live.get("sha256")))
    elif not tree_verified:
        pass
    elif not verified:
        failures.append("this run built %s but no verified rootfs digest was handed in (--verified-sha256)" % asset)
    elif local.get("sha256") != verified:
        failures.append("the lib carries payload %s, the rootfs job verified %s" % (local.get("sha256"), verified))
    return failures


def main(argv):
    no_tree = "--no-verified-tree" in argv
    probe = "--probe-mirror" in argv
    argv = [a for a in argv if a not in ("--no-verified-tree", "--probe-mirror")]
    if len(argv) not in (2, 4) or (len(argv) == 4 and argv[2] != "--verified-sha256") or (no_tree and len(argv) != 2):
        print(__doc__.split("\n\n")[1], file=sys.stderr)
        return 2
    app, variant = argv[0].rstrip("/"), argv[1]
    verified_file = argv[3] if len(argv) == 4 else None

    lib = load(os.path.join(app, "fleet-lib.json"))
    companion = next(c for c in load(os.path.join(app, "build.json"))["release"]["companions"]
                     if c["id"] == lib["companion"])
    asset = (companion.get("assets") or {}).get(variant) or companion["asset"]
    row_id = "lib-%s" % lib["module"]
    row = next((a for a in load(FLEET)["apps"] if a["id"] == row_id), None)
    if row is None:
        print("FAIL   %s has no row %s" % (FLEET, row_id))
        return 1
    url = row["release_url"].rsplit("/", 1)[0] + "/" + asset

    failures = []
    live = manifest(RemoteFile(url))
    print("live   %s -> %s" % (url, json.dumps(live)))
    failures += row_failures(live, asset, row_id, row)

    built = os.path.join(ROOT, app, "dist", asset)
    if probe:
        import tempfile
        built = os.path.join(tempfile.mkdtemp(prefix="mirror-probe-"), asset)
        with urllib.request.urlopen(url, timeout=600) as r, open(built, "wb") as out:
            for block in iter(lambda: r.read(1 << 20), b""):
                out.write(block)
        open(built + MIRROR_MARKER, "w").close()
        print("probe  downloaded %s (%d bytes) as the mirror step does; nothing is published" % (asset, os.path.getsize(built)))
    if os.path.isfile(built):
        local = manifest(built)
        digest = sha256(built)
        sidecar = fetch_text(url + ".sha256").split()[0]
        mirrored = os.path.isfile(built + MIRROR_MARKER)
        print("built  %s sha256=%s -> %s%s" % (built, digest, json.dumps(local), " (MIRRORED from the release)" if mirrored else ""))
        verified = None
        if verified_file and os.path.isfile(verified_file):
            with open(verified_file, encoding="utf-8") as f:
                verified = f.read().split()[0]
            print("tested %s (the tree verify-rootfs.sh ran)" % verified)
        failures += judge_built(local, live, digest, sidecar, verified, mirrored, asset, not no_tree)
    else:
        print("built  nothing this run (companion gate skipped): only the live asset vs the row is judged")

    for f in failures:
        print("::error::FAIL — %s" % f)
    if not failures:
        print("ok     %s on the release is %s, the row's derived version%s" % (
            asset, live.get("version"), ", and the bytes this run built and verified" if os.path.isfile(built) else ""))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
