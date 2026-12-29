"""#1495 hierarchy guard (app side): the committed data/c3_hierarchy.json IS the app tree of build.json ui.sections plus the declared
route/tool mapping; no route or tool pattern has two owners; every new category has its fragment arm and catalog map."""
import sys, os as _o
sys.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), "..", "data"))
import gen_vm_hosts
import gen_c3_hierarchy
import json, os, re, subprocess, sys, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.join(HERE, "..")
sys.path.insert(0, HERE)
sys.dont_write_bytecode = True
from c3src import at, walk as c3walk  # noqa: E402  #2216 sources live in src/main or src/commonMain
D = os.path.join(APP, "data")
def J(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def leaves(nodes, pre=""):
    for n in nodes:
        p = pre + n["id"]
        if n.get("children"):
            yield from leaves(n["children"], p + "/")
        else:
            yield p, n


def api_score(pat):
    segs = pat.strip("/").split("/")
    return (sum(1 for s in segs if not s.startswith(":") and s != "*"), not pat.endswith("*"))


def api_match(pat, path):
    a, b = pat.strip("/").split("/"), path.strip("/").split("/")
    if a[-1] == "*":
        return len(b) >= len(a) and all(x.startswith(":") or x == y for x, y in zip(a[:-1], b))
    return len(a) == len(b) and all(x.startswith(":") or x == y for x, y in zip(a, b))


class Hierarchy(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.h = J(os.path.join(D, "c3_hierarchy.json"))
        cls.ui = gen_c3_hierarchy.split_sections(J(os.path.join(APP, "build.json"))["ui"])  # #2171 Containers is merged into Projects; the API tree keeps /containers
        cls.leaves = dict(leaves([x for s in cls.h["sections"] for x in [s]]))

    def test_generated_files_are_fresh(self):
        r = subprocess.run([sys.executable, "-I", os.path.join(D, "gen_c3_hierarchy.py"), "--check"], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)

    def test_the_tree_is_the_app_tree(self):
        self.assertEqual([s["id"] for s in self.h["sections"]], [s["id"] for s in self.ui["sections"]])
        for s in self.ui["sections"]:
            ids = set()
            def walk(parent, p):  # #2047 pages nest to any depth (Network > VPN > Topo > ...)
                if p.get("pages"):
                    for q in p["pages"]:
                        walk(p["id"], q)
                else:
                    ids.add(p["id"][len(parent) + 1:] if parent and p["id"].startswith(parent + "_") else p["id"])
            for p in s.get("pages", []):
                walk(None, p)
            hs = next(x for x in self.h["sections"] if x["id"] == s["id"])
            got = {p.split("/")[-1] for p, _ in leaves(hs.get("children", []))}
            self.assertEqual(ids, got, s["id"])
            for p in s.get("pages", []):
                label = next((c["label"] for c in (hs.get("children") or []) if c["id"] == p["id"]), None)
                if hs.get("children") and label is not None:
                    self.assertEqual(label, p["label"])

    def test_ops_and_infra_rows_of_the_owner(self):
        by = {s["id"]: s for s in self.h["sections"]}
        self.assertEqual([g["id"] for g in by["infra"]["children"]], ["prov_services", "prov_domains", "prov_self", "hosts_users", "hosts_kernel", "hosts_container", "st_shared", "st_host"])  # #2469
        self.assertEqual([g["id"] for g in by["ops"]["children"]], ["alerts", "ops_health", "self_healing", "analytics", "obs"])  # #2206 Alerts first, Logs last
        self.assertEqual([g["id"] for g in by["ops"]["children"][0]["children"]], ["apps", "websites", "infra", "network", "stores", "obsv"])  # #2206 Alerts is only the six channel pages
        self.assertEqual([g["id"] for g in by["network"]["children"][0]["children"]][:2], ["net_readme", "net"])  # #2218 Home row: ReadMe | Topo | Health
        self.assertEqual([g["id"] for g in by["network"]["children"]], ["home", "vpn", "routing", "dns", "sso"])
        # #2047 Services is Projects: the Cloud Me > Proj rows, generated (data/gen_projects_nav.py)
        self.assertEqual([g["id"] for g in by["projects"]["children"]][:3], ["home", "prj-unix", "prj-cg"])
        self.assertEqual(self.h["bottom_nav"], ["infra", "network", "projects", "home", "agi", "stores", "ops"])  # #2250 Topology moved under Infra > Diagrams
        self.assertEqual([g["id"] for g in by["containers"]["children"]], ["all"] + [p["id"] for p in json.load(open(os.path.join(os.path.dirname(__file__), "..", "data", "container_projects.json")))["projects"]] + __import__("sys").modules["gen_vm_hosts"].page_ids("vm-", os.path.join(os.path.dirname(__file__), "..", "data")))
        self.assertEqual([f["id"] for f in self.h["containers"]["filters"]], ["mcp", "api", "apps", "db", "repo"])

    def test_every_leaf_owns_or_inherits(self):
        for p, n in self.leaves.items():
            if "same_as" in n:
                self.assertIn(n["same_as"], self.leaves, p)
                self.assertNotIn("api", n)
            else:
                self.assertIn("api", n, p)
                self.assertIn("mcp", n, p)

    def test_no_pattern_has_two_owners(self):
        seen = {}
        for p, n in self.leaves.items():
            for pat in n.get("api", []):
                self.assertFalse(("api", pat) in seen, f"{pat} owned by {p} and {seen.get(('api', pat))}")
                seen[("api", pat)] = p
            for pat in n.get("mcp", []):
                self.assertFalse(("mcp", pat) in seen, f"{pat} owned by {p} and {seen.get(('mcp', pat))}")
                seen[("mcp", pat)] = p
        # two different API patterns that match the same concrete path with the same specificity are ambiguous
        pats = [(pat, p) for p, n in self.leaves.items() for pat in n.get("api", [])]
        for pat, p in pats:
            probe = "/" + "/".join("x" if s in (":", "*") or s.startswith(":") else s for s in pat.strip("/").split("/"))
            if pat.endswith("*"):
                probe += "/x"
            hits = [(api_score(q), q) for q, _ in pats if api_match(q, probe)]
            top = max(hits)[0]
            self.assertEqual(len([h for h in hits if h[0] == top]), 1, f"{pat}: ambiguous with {hits}")

    def test_every_new_category_has_a_fragment_arm_and_a_catalog_map(self):
        mp = J(os.path.join(D, "c3_hierarchy_map.json"))
        ops = J(os.path.join(D, "ops_maps.json"))["maps"]
        with open(at(os.path.join(APP, "app/src/main/java/com/diegonmarcos/cloudc3/pages/TabFragments.kt")), encoding="utf-8") as f:
            tabs = f.read()
        for path in mp["catalog_pages"]:
            leaf = path.split("/")[-1]
            self.assertIn(path, self.leaves)
            self.assertTrue(any(k.startswith("hier_") and k.endswith(leaf) for k in ops), path)
            m = re.search(r'"%s" -> (OpsMapFragment\.newInstance\("hier_|InfraSectionFragment\.newInstance\(InfraSections\.|NetViewerFragment\.newInstance\(leafId\)|SubTabsFragment\.newInstance\("net_|XrayFragment\.newInstance\((?:view)?\))' % re.escape(leaf), tabs)
            self.assertIsNotNone(m, path)
            if m.group(1).startswith("XrayFragment"):
                # #1955 C Tests is X-ray C3: its Suites tab must still be this hier_ catalog map
                with open(at(os.path.join(APP, "app/src/main/java/com/diegonmarcos/cloudc3/pages/XrayModel.kt")), encoding="utf-8") as f:
                    self.assertRegex(f.read(), r'SUITES_MAP = "hier_[a-z_]*%s"' % re.escape(leaf), path)
            if m.group(1).startswith(("NetViewerFragment", "SubTabsFragment")):
                # #1955 A, #2012 a Network page (or an in-page section of a merged one) behind the Table|Graph switch: its Table mode must still be the hier_ catalog map
                with open(at(os.path.join(APP, "app/src/main/java/com/diegonmarcos/cloudc3/pages/NetViewerFragment.kt")), encoding="utf-8") as f:
                    self.assertRegex(f.read(), r'"%s" -> "hier_' % re.escape(leaf), path)


if __name__ == "__main__":
    unittest.main()
