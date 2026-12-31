# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud_android_fleet_configs.py ───
#!/usr/bin/env python3
"""cloud_android_fleet_configs -- #2216 the Configs General / About declaration of an app, derived exactly as libs/ui-nav-bars/fleet-configs.gradle does.

The Android build bakes it as libs:ui-nav-bars' BuildConfig.FLEET_CONFIGS_B64 (base64 of one JSON object) from the CONSUMING app's build.json and the
public fleet declarations; FleetConfigs.kt decodes it. The generated web root (cloud-android-web-root.py) bakes the same field from the same inputs
through this module, so the wasm Configs pages show what the APK shows.

The one difference is G6 (nothing private in a public page): the gradle also reads two fleet-private files (fleet-private-data/perms-catalogue.json for
the permission labels and kinds, fleet-private-data/fleet-config.json for the data-store list). A public wasm never carries them: [derive] with
public_only=True reads neither, so a permission shows its id where the APK shows its label, and the data-store list is empty. Every other field is
the gradle's, key for key, in the gradle's order.

A change to one is a change to both (the two are read side by side; web-root.test.sh checks the generated field decodes to this object's keys).
"""
import base64, json, os, re
from datetime import datetime, timezone


def _load(path):
    try:
        return json.load(open(path, encoding="utf-8"))
    except (OSError, ValueError):
        return None


def app_build_json(start_dir):
    """The nearest build.json at or above [start_dir] that carries `configs_pages` (fcAppBuildJson)."""
    d = os.path.realpath(start_dir)
    while True:
        f = os.path.join(d, "build.json")
        if os.path.isfile(f) and '"configs_pages"' in open(f, encoding="utf-8").read():
            return f
        up = os.path.dirname(d)
        if up == d:
            return None
        d = up


def _bgnet_jobs(app, libs_dir):
    jobs = {}

    def add(lst, origin):
        for j in (lst if isinstance(lst, list) else []):
            if not isinstance(j, dict):
                continue
            jid = j.get("id") or ""
            if not re.fullmatch(r"[a-z0-9][a-z0-9._-]*", jid):
                continue
            num = lambda v: v if isinstance(v, (int, float)) and not isinstance(v, bool) else 0
            jobs[jid] = {"id": jid, "metered": j.get("metered") or "never", "budget_mb_per_day": num(j.get("metered_budget_mb_per_day")),
                         "run_mb": num(j.get("unmetered_budget_mb_per_run")), "max_attempts": num(j.get("max_attempts")),
                         "store": j.get("store") or "", "why": j.get("why") or "", "origin": j.get("lib") or origin}
    core = _load(os.path.join(libs_dir, "core", "bgnet-jobs.json"))
    if core is not None:
        add(core.get("jobs"), "lib")
    bn = app.get("background_network")
    add(bn.get("jobs") if isinstance(bn, dict) else None, "app")
    return list(jobs.values())


def derive(app_file, libs_dir, sha, build_date, public_only=True):
    """The JSON object fleetConfigsB64 encodes, for the app whose build.json is [app_file] (None: the gradle's '' case, returned as None)."""
    if app_file is None:
        return None
    app = _load(app_file) or {}
    app_dir_abs = os.path.dirname(app_file)
    repo = os.path.dirname(app_dir_abs)
    sibling = lambda d: _load(os.path.join(repo, d, "build.json"))
    decl = _load(os.path.join(repo, "aa_cloud-superapp/data/fleet-endpoints.json")) or {}
    services = ((decl.get("fleet_endpoints") or {}).get("services")) or []
    cp = app.get("configs_pages") or {}
    about = dict(cp.get("about") or {})
    backends = []
    for b in about.get("backends") or []:
        s = next((x for x in services if x.get("id") == b.get("id")), None) or {}
        mesh = ""
        if s.get("mesh_dns"):
            mesh = "%s://%s%s%s" % (s.get("mesh_scheme") or "http", s["mesh_dns"], (":%s" % s["mesh_port"]) if s.get("mesh_port") else "", s.get("mesh_path") or "")
        backends.append({"id": b.get("id"), "why": b.get("why") or "", "kind": s.get("kind") or "", "mesh": mesh})
    about["backends"] = backends
    app_dir = os.path.basename(app_dir_abs)
    about["repo"] = "https://github.com/diegonmarcos/cloudy-u-android/tree/main/" + app_dir
    curated = _load(os.path.join(repo, "licenses/curated.json"))
    cdirs = (curated or {}).get("directories") or {}
    about["license"] = ((cdirs.get(app_dir) or {}).get("licence") or "") if curated is not None else ""
    ws_port = ((sibling("ac_cloud-c3-webserver") or {}).get("runtime") or {}).get("port")
    about["crash"] = "http://127.0.0.1:%s/__app__/api/crashes" % ws_port if ws_port else ""
    dbg = _load(os.path.join(app_dir_abs, "debug-api.json"))
    ports = (dbg or {}).get("ports") or {}
    port = ports.get((app.get("android") or {}).get("application_id") or "") or (list(ports.values())[0] if len(ports) == 1 else None)
    about["debug"] = "http://127.0.0.1:%s/" % port if port else ""
    spec = _load(os.path.join(repo, "1_cicd/src/data/configs-pages.json")) or {}
    catalogue = [] if public_only else ((_load(os.path.join(repo, "fleet-private-data/perms-catalogue.json")) or {}).get("entries") or [])

    def perm_why(pid):
        return ((cp.get("about") or {}).get("perms_why") or {}).get(pid) or (spec.get("perm_why") or {}).get(pid) or ""

    def perm_use(pid, helper):
        e = next((x for x in catalogue if x.get("id") == pid), None) or {}
        return {"id": pid, "label": e.get("label") or pid, "kind": e.get("kind") or "", "why": perm_why(pid), "helper": helper}
    perms = app.get("perms") or {}
    about["perms"] = [perm_use(p, "") for p in perms.get("needs") or []] + \
        [perm_use(p, h.get("label") or h.get("pkg") or "") for h in perms.get("helpers") or [] for p in h.get("needs") or []]
    fc_app = None
    if not public_only:
        fc = _load(os.path.join(repo, "fleet-private-data/fleet-config.json")) or {}
        fc_app = next((a for a in (fc.get("apps") or {}).values() if a.get("module") == app_dir), None)
    about["stores"] = [{"id": it.get("id") or "", "path": it.get("path") or "", "class": it.get("class") or "", "doc": it.get("doc") or ""}
                       for it in ((fc_app or {}).get("items") or [])]
    modules = set((app.get("modules") or {}).keys())
    about["diagnostics"] = [v for k, v in (spec.get("diagnostics") or {}).items() if not k.startswith("_") and (k in modules or k == "libs:crash")]
    cur = (cdirs.get(app_dir) or {}) if curated is not None else {}
    about["origin"] = (spec.get("origin_label") or {}).get(cur.get("kind") or "") or (cur.get("kind") or "")
    about["upstream"] = ("%s%s" % (cur["upstream_module"], (" (%s)" % cur["what"]) if cur.get("what") else "")) if cur.get("upstream_module") else ""
    about["credits"] = (cp.get("about") or {}).get("credits") or ""
    related = []
    for r in (cp.get("about") or {}).get("related") or []:
        b = sibling(r.get("app")) or {}
        related.append({"app": r.get("app"), "name": b.get("display_name") or b.get("name") or r.get("app"),
                        "pkg": (b.get("android") or {}).get("application_id") or "", "why": r.get("why") or ""})
    about["related"] = related
    about["support"] = "https://github.com/diegonmarcos/cloudy-u-android/issues"
    for k in ("perms_why", "what"):
        about.pop(k, None)
    if not about.get("description"):
        about["description"] = (cp.get("about") or {}).get("what") or ""
    rel = app.get("release") or {}
    assets = {}
    for v in (rel.get("variants") if isinstance(rel.get("variants"), list) else []):
        if v.get("gh_asset") and v.get("abis"):
            assets[v["abis"][0]] = v["gh_asset"]
    if not assets and (rel.get("gh_release") or {}).get("asset_name"):
        assets["*"] = rel["gh_release"]["asset_name"]
    bn = app.get("background_network") if isinstance(app.get("background_network"), dict) else {}
    stores = bn.get("stores") if isinstance(bn.get("stores"), list) else []
    android = app.get("android") or {}
    return {
        "app": app_dir,
        "name": app.get("display_name") or app.get("name") or "",
        "version": android.get("version_name") or "",
        "version_code": android.get("version_code") or 0,
        "sha": (sha or "local")[:12],
        "build_date": build_date,
        "application_id": android.get("application_id") or "",
        "store_pkg": ((sibling("ac_cloud-store") or {}).get("android") or {}).get("application_id") or "",
        "superapp_pkg": ((sibling("aa_cloud-superapp") or {}).get("android") or {}).get("application_id") or "",
        "general": cp.get("general") or {},
        "about": about,
        "agents": [{"id": a.get("id") or "", "name": a.get("name") or "", "kind": a.get("kind") or "", "trigger": a.get("trigger") or "",
                    "summary": a.get("summary") or ""} for a in (app.get("fleet_agents") if isinstance(app.get("fleet_agents"), list) else []) if isinstance(a, dict)],
        "cache_stores": [{"id": st.get("id") or "", "label": st.get("label") or "", "path": st.get("path") or "", "what": st.get("what") or "",
                          "refetch_cost": st.get("refetch_cost") or "", "invalidation": st.get("invalidation") or "",
                          "survives_update": st["survives_update"] if isinstance(st.get("survives_update"), bool) else True}
                         for st in stores if isinstance(st, dict)],
        "update": {"repo": "diegonmarcos/cloudy-u-android", "tag": (rel.get("gh_release") or {}).get("rolling_tag") or "latest", "assets": assets,
                   "wasm": (app.get("web") or {}).get("gh_asset") or "", "js": (app.get("web_js") or {}).get("gh_asset") or "", "web": (app.get("web") or {}).get("portal_slug") or ""},
        "bgnet_jobs": _bgnet_jobs(app, libs_dir),
    }


def b64(app_file, libs_dir, sha, when=None, public_only=True):
    """FLEET_CONFIGS_B64 as the gradle writes it ('' when no consuming app declares configs_pages)."""
    when = when or datetime.now(timezone.utc)
    obj = derive(app_file, libs_dir, sha, when.strftime("%Y-%m-%d %H:%M UTC"), public_only)
    if obj is None:
        return ""
    return base64.b64encode(json.dumps(obj, separators=(",", ":"), ensure_ascii=False).encode("utf-8")).decode()
