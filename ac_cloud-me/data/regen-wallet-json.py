#!/usr/bin/env python3
"""data/files/wallet/** + data/wallet-decl/*.json → ac_cloud-wallet/app/src/main/assets/wallet.json

The file tree is the source. Cloud Wallet reads one bundled JSON because its
decks want the whole set in memory at once, so that file is this tree flattened
— not a second copy to edit. Edit a record here, run this, commit both.

  ./data/regen-wallet-json.py           rewrite wallet.json from the tree
  ./data/regen-wallet-json.py --check   exit 1 if it would change (drift)

ponytail: a script plus a drift check, not a Gradle generator in the wallet
app — same guarantee, and a bug here cannot break that app's build. Move it
into ac_cloud-wallet/app/build.gradle if the tree ever outgrows one commit.
"""
import collections, json, os, sys

HERE   = os.path.dirname(os.path.abspath(__file__))
TREE   = os.path.join(HERE, "files", "wallet")
# #2489 what only Cloud Wallet draws with (mock seed, specimen image layout): beside the tree, so Buro > Wallet does not list it
DECL   = os.path.join(HERE, "wallet-decl")
# #2489 Cloud Wallet generates these from the mock seed; the tree keeps its own for Buro > Wallet
GENERATED = {"ids": ("number", "tagline"), "docs": ("number", "tagline")}
TARGET = os.path.normpath(os.path.join(
    HERE, "..", "..", "ac_cloud-wallet", "app", "src", "main", "assets", "wallet.json"))

# wallet.json array → the folder holding it. `{country}` is one level of
# per-record fan-out; the key order here is the key order of the output.
MAP = collections.OrderedDict([
    ("vcards",   "vcards"),
    ("cards",    "pay"),
    ("passes",   "events/passes"),
    ("tickets",  "events/tickets"),
    ("ids",      "ids/id/{country}"),
    ("docs",     "ids/doc/{country}"),
    ("bookings", "events/bookings"),
])


# #2528 the redesign's declarations are written in wallet.json itself, not in the tree: kept as they are
OWN = ("documents", "account", "home")


def collect(folder):
    """Every .json under folder, ordered by its `order` (#2489, pay cards), then id —
    which is the order the decks show."""
    root = os.path.join(TREE, folder.split("{")[0].rstrip("/"))
    out = []
    for dirpath, _, names in os.walk(root):
        for n in sorted(names):
            if n.endswith(".json"):
                out.append(json.load(open(os.path.join(dirpath, n))))
    return sorted(out, key=lambda r: (r.get("order", 0), r["id"]))


def build():
    # ids/ holds id/ and doc/ side by side; each pattern takes only its own.
    doc = collections.OrderedDict()
    for key, folder in MAP.items():
        drop = GENERATED.get(key, ()) + ("order",)
        doc[key] = [{k: v for k, v in r.items() if k not in drop} for r in collect(folder)]
    return doc


def decl(name):
    return json.load(open(os.path.join(DECL, name + ".json")), object_pairs_hook=collections.OrderedDict)


def main():
    doc = build()
    if not any(doc.values()):
        sys.exit(f"refusing to write an empty wallet.json — is {TREE} there?")
    records = sum(len(v) for v in doc.values())
    doc["mock"], doc["specimens"] = decl("mock"), decl("specimens")
    current = json.load(open(TARGET), object_pairs_hook=collections.OrderedDict)
    if "--check" in sys.argv:
        if [(k, v) for k, v in current.items() if k not in OWN] != list(doc.items()):
            sys.exit(f"DRIFT: {TARGET} does not match data/files/wallet/ — run {sys.argv[0]}")
        print(f"wallet.json matches the tree ({records} records)")
        return
    doc.update((k, current[k]) for k in OWN if k in current)
    open(TARGET, "w").write(json.dumps(doc, indent=2, ensure_ascii=False) + "\n")
    print(f"wrote {TARGET} ({records} records)")


main()
