# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-ship-repo-workflow-engine.sh ───
#!/bin/sh
# ╔══════════════════════════════════════════════════════════════════╗
# ║ cloud-android-ship-repo-workflow-engine                          ║
# ║                                                                  ║
# ║ Compiles each config tier's src/ → that tier's dist/ and deploys ║
# ║ generated artifacts to .github/, .gitmodules, gitconfig, hooks.   ║
# ║                                                                  ║
# ║ Invoked as: ./9_others/build.sh (via symlink)                    ║
# ╚══════════════════════════════════════════════════════════════════╝
set -eu

# Repo root by upward search, not a fixed ../ count. This script has moved
# twice now (1_configs/src/scripts → 1_configs/src/gha/scripts →
# 1_cicd/src/scripts) and each time a literal ../../.. would have resolved one
# level off, silently, with every path built from it landing in the wrong place.
CLOUD_ANDROID_ROOT="${CLOUD_ANDROID_ROOT:-$(_d="$(cd "$(dirname "$0")" && pwd)"; while [ "$_d" != "/" ] && [ ! -e "$_d/.git" ]; do _d="$(dirname "$_d")"; done; printf '%s' "$_d")}"

# Config tiers. Each owns its own dist/, so a source and its compiled form sit
# together instead of every artifact landing in one flat 1_configs/dist.
GIT_SRC="$CLOUD_ANDROID_ROOT/_dotfiles/git/src";     GIT_DIST="$CLOUD_ANDROID_ROOT/_dotfiles/git/dist"
APPS_SRC="$CLOUD_ANDROID_ROOT/_dotfiles/apps/src";   APPS_DIST="$CLOUD_ANDROID_ROOT/_dotfiles/apps/dist"
CICD_SRC="$CLOUD_ANDROID_ROOT/1_cicd/src";   CICD_DIST="$CLOUD_ANDROID_ROOT/1_cicd/dist"
LIB_SRC="$CLOUD_ANDROID_ROOT/9_others/src"

. "$CICD_SRC/scripts/cloud-android-ship-lib.sh"

# 1_cicd/dist is DERIVED IN FULL from 1_cicd/src, so it is rebuilt from empty
# rather than copied over. Copying over only ever adds: a file deleted from
# src/ stayed in dist/ forever, and dist/scripts is what GitHub actually runs
# (.github/workflows/scripts symlinks to it). That accumulation is exactly the
# drift this generator is supposed to prevent, and it had already produced
# three fossils -- a literal file named "*.sh" from a glob that once failed to
# expand, and two guards that src/ deleted but dist/ kept serving.
#
# Only these three directories are purged. .github/workflows is NOT, because
# it holds workflows with no source (enhance-silence-guard.yml,
# ship-superapp-data-regen.yml) that a purge would silently delete; and the
# dotfiles tier is additive on purpose because its targets mix managed config
# with per-machine state.
# one generator run at a time in this clone (it purges dist): see cloud-android-workflow-lock.sh
. "$CICD_SRC/scripts/cloud-android-workflow-lock.sh"
workflow_lock "$CLOUD_ANDROID_ROOT"
# ── fail-safe (#2208): all or nothing ──
# This generator purges dist and then runs validators (guard-trigger paths, trigger sync, source guards) that can exit 1 many steps
# later. Before that, a failed run left dist and the workflows half-written (a path in guard-triggers.json that did not exist yet
# deleted ~400 generated files). Every tree it rewrites is snapshotted first and a non-zero exit puts them back byte for byte, so a
# failed run changes nothing. (The dotfiles tiers are additive by design and are not rewritten by the steps that can fail.)
_SNAP="$(mktemp -d)"
_PROTECT="1_cicd/dist 1_cicd/src/cicd .github/workflows .github/actions"
for _p in $_PROTECT; do
    [ -d "$CLOUD_ANDROID_ROOT/$_p" ] || continue
    mkdir -p "$_SNAP/$(dirname "$_p")"
    cp -a "$CLOUD_ANDROID_ROOT/$_p" "$_SNAP/$_p"
done
_failsafe_restore() {
    _rc=$?
    trap - EXIT
    if [ "$_rc" -ne 0 ]; then
        echo "workflow generator failed (exit $_rc): restoring $_PROTECT to what they were" >&2
        for _p in $_PROTECT; do
            [ -d "$_SNAP/$_p" ] || continue
            rm -rf "$CLOUD_ANDROID_ROOT/$_p"
            cp -a "$_SNAP/$_p" "$CLOUD_ANDROID_ROOT/$_p"
        done
    fi
    rm -rf "$_SNAP"
    exit "$_rc"
}
trap _failsafe_restore EXIT
rm -rf "$CICD_DIST/scripts" "$CICD_DIST/cicd" "$CICD_DIST/actions" "$CICD_DIST/data"
mkdir -p "$CICD_DIST/scripts" "$CICD_DIST/cicd" "$CICD_DIST/actions" "$CICD_DIST/data" \
         "$GIT_DIST/hooks" "$GIT_DIST/modules"
# #2441 the WebApps publisher list of webapps-nav-sync.yml, rewritten from src/cicd: a write to a protected tree, so it runs after the snapshot
bash "$CICD_SRC/scripts/test/webapps-wasm-trigger.test.sh" --write || exit 1
# test hook (taxonomy of failures the fail-safe test injects): fail right after the purge
[ "${CLOUD_ANDROID_ENGINE_FAULT:-}" != "after-purge" ] || { echo "injected fault after the dist purge" >&2; exit 1; }

# ── scripts: copy source → dist with read-only header ──────────────
log_step "dist/scripts"
for f in "$CICD_SRC/scripts/"*.sh "$CICD_SRC/scripts/"*.py; do
    [ -e "$f" ] || continue
    base=$(basename "$f")
    {
        echo "# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/$base ───"
        cat "$f"
    } > "$CICD_DIST/scripts/$base"
    chmod +x "$CICD_DIST/scripts/$base"
done

# ── prune dist artifacts whose source is gone ──────────────────────
#
# Every loop in this generator WRITES into dist/ and none of them removes, so a
# renamed or deleted source leaves its old artifact behind for ever. That twin is
# executable, carries the same GENERATED header and looks entirely current, and
# `.github/workflows/generated-up-to-date` then fails on it — not only for the
# commit that caused it, but for the next stranger who pushes on top, who has no
# idea what the diff is about. Renaming the enhance silence guard did exactly that.
#
# dist/ is derived in full, so a file in it with no source is not history, it is
# residue. Deliberately limited to the two dist directories this script generates:
# .github/workflows/ is NOT pruned, because a workflow can legitimately live there
# without a source in this tier and deleting a live one is not a generator's call.
log_step "prune dist artifacts with no source"
for _pair in "scripts" "cicd"; do
    _dist="$CICD_DIST/$_pair"; _src="$CICD_SRC/$_pair"
    for _f in "$_dist"/*; do
        [ -e "$_f" ] || continue
        _b=$(basename "$_f")
        [ -e "$_src/$_b" ] || { echo "  pruned $_pair/$_b — 1_cicd/src/$_pair/$_b no longer exists"; rm -f "$_f"; }
    done
done
unset _pair _dist _src _f _b

# ── Cloud C3's byte-equal copy of the CI taxonomy (#2210) ──
sh "$CICD_SRC/scripts/cloud-android-taxonomy-c3-copy.sh" "$CLOUD_ANDROID_ROOT"

# ── cicd: engine ↔ vendored build.sh parity ────────────────────────
#
# Every app ships a VENDORED COPY of its engine at <app>/build.sh, and the ship
# workflow runs THAT file — 1_cicd/src/scripts/*-engine.sh is only its source.
# Editing the engine alone changes nothing at ship time, which is exactly how
# the ABI gate and the GHCR auto-delete gate came to exist in the engine and
# not in the file GitHub executed. That drift then produced two wrong outage
# diagnoses in one day, because the code being read was not the code running.
#
# So the copy relationship is now DECLARED (build.json::vendored_engine) and
# ENFORCED here: byte-identical or the generator goes red. It is also why the
# publish gate hashes the vendored build.sh rather than the engine — a
# parity-fixing sync lands in the app tree and correctly republishes that app.
log_step "verify engine ↔ vendored build.sh parity"
_parity_bad=0
for _bj in "$CLOUD_ANDROID_ROOT"/*/build.json; do
    [ -e "$_bj" ] || continue
    ! python3 "$CICD_SRC/scripts/cloud_android_app_dirs.py" "$CLOUD_ANDROID_ROOT" "$(dirname "$_bj")" || continue
    _app="$(basename "$(dirname "$_bj")")"
    _eng="$(jq -r '.vendored_engine // empty' "$_bj")"
    [ -n "$_eng" ] || continue
    _src="$CICD_SRC/scripts/$_eng"
    if [ ! -f "$_src" ]; then
        log_error "$_app/build.json declares vendored_engine=$_eng — no such engine in 1_cicd/src/scripts/"
        _parity_bad=1; continue
    fi
    if ! cmp -s "$_src" "$CLOUD_ANDROID_ROOT/$_app/build.sh"; then
        log_error "$_app/build.sh has DRIFTED from its engine $_eng — the vendored copy is what CI runs"
        log_error "  resync with: cp 1_cicd/src/scripts/$_eng $_app/build.sh"
        _parity_bad=1
    fi
done
unset _bj _app _eng _src
[ "$_parity_bad" = "0" ] || exit 1
unset _parity_bad

# ── cicd: render the ship workflows a build mode selects ────────────
#
# An app whose build.json declares build.mode does not own a hand-written ship
# workflow: 1_cicd/src/cicd/ship-<name>.yml is RENDERED from
# 1_cicd/src/templates/ship-<mode>.yml.in, with the app's directory, name, host,
# engine and shared module directories substituted from that build.json. It is
# rendered BEFORE the trigger sync and the published-nothing guard below, so
# both apply to it exactly as they apply to every other ship workflow.
#
# REFUSES to render a mode with no template, a template placeholder with no
# value, or a mode declared without the host that decides where it runs — a
# workflow with `runs-on:` left empty is not a workflow GitHub will run.
log_step "render ship workflows selected by build.json::build.mode"
python3 - "$CLOUD_ANDROID_ROOT" <<'PYRENDER' || exit 1
import glob, json, os, re, sys

root = sys.argv[1]
sys.path.insert(0, os.path.join(root, "1_cicd/src/scripts")); sys.dont_write_bytecode = True
from cloud_android_app_dirs import foreign  # noqa: E402
bad = []

for build_json in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
    if foreign(root, os.path.dirname(build_json)):
        continue
    config = json.load(open(build_json))
    build = config.get("build") if isinstance(config.get("build"), dict) else {}
    mode = build.get("mode")
    if not mode:
        continue
    app = os.path.basename(os.path.dirname(build_json))
    template = os.path.join(root, "1_cicd/src/templates", "ship-%s.yml.in" % mode)
    if not os.path.isfile(template):
        bad.append("%s/build.json: build.mode %r has no 1_cicd/src/templates/ship-%s.yml.in" % (app, mode, mode))
        continue
    missing = [k for k in ("name", "vendored_engine") if not config.get(k)] + ([] if build.get("host") else ["build.host"])
    if missing:
        bad.append("%s/build.json: build.mode %r needs %s" % (app, mode, ", ".join(missing)))
        continue

    modules = build.get("modules") if isinstance(build.get("modules"), dict) else {}
    module_dirs = sorted(os.path.normpath(os.path.join(app, m["dir"]))
                         for m in modules.values() if isinstance(m, dict) and m.get("dir"))
    values = {
        "APP_DIR": app,
        "APP_NAME": config["name"],
        "BUILD_HOST": build["host"],
        "ENGINE": config["vendored_engine"],
        "MODULE_TRIGGER_PATHS": "\n".join('      - "%s/**"' % d for d in module_dirs),
    }
    text = open(template).read()
    for key, value in values.items():
        text = text.replace("@%s@" % key, value)
    leftover = sorted(set(re.findall(r"@[A-Z_]+@", text)))
    if leftover:
        bad.append("%s: template placeholders with no value: %s" % (os.path.basename(template), " ".join(leftover)))
        continue

    out = os.path.join(root, "1_cicd/src/cicd", "ship-%s.yml" % config["name"])
    if not os.path.exists(out) or open(out).read() != text:
        open(out, "w").write(text)

for b in bad:
    print("  " + b, file=sys.stderr)
sys.exit(1 if bad else 0)
PYRENDER

# ── cicd: render the wasm ship workflows (#876) ──────────────────────
#
# A SECOND, independent pass: an app whose build.json declares a `web` block ships a
# Kotlin/Wasm page next to its APK, from 1_cicd/src/templates/ship-wasm.yml.in to
# 1_cicd/src/cicd/ship-<name>-wasm.yml. It is a separate workflow because it ships
# ALONE (a web edit must not republish an APK, an APK edit must not rebuild the
# page), so the app's APK workflow excludes <app>/<web.dir> (see the trigger sync
# below) and this one watches only: the web dir, the shared web root, the
# src/commonMain of each lib ab_cloud-libs-shared/web/web.json::libs names, the
# page's tester and its own generated file + template. Every one of those must be
# declared in rebuild-isolation.json::explicit_inputs for the web dir, which is how
# the isolation guard keeps a widened trigger from going unnoticed.
#
# REFUSES to render a `web` block missing a field, a template placeholder with no
# value, or a web.json libs entry with no src/commonMain/kotlin (a lib joins the page
# only once its commonMain exists; cloud-android-wasm-purity-guard.py then holds it).
log_step "render wasm ship workflows selected by build.json::web"
python3 - "$CLOUD_ANDROID_ROOT" <<'PYWASM' || exit 1
import glob, json, os, re, sys

root = sys.argv[1]
sys.path.insert(0, os.path.join(root, "1_cicd/src/scripts")); sys.dont_write_bytecode = True
from cloud_android_app_dirs import foreign  # noqa: E402
bad = []
template = os.path.join(root, "1_cicd/src/templates/ship-wasm.yml.in")
web_list = os.path.join(root, "ab_cloud-libs-shared/web/web.json")   # #2463 no shared web root = no lib of one
web_libs = (json.load(open(web_list)).get("libs") or []) if os.path.isfile(web_list) else []

# #2203 an app with no web block must be named in web-rollout-pending.json, a list that only shrinks.
pending_file = os.path.join(root, "1_cicd/src/data/web-rollout-pending.json")
pending = json.load(open(pending_file)) if os.path.isfile(pending_file) else {"apps": [], "count": 0}
if pending.get("count") != len(pending["apps"]):
    bad.append("web-rollout-pending.json: count %s != %d apps (a removed entry lowers it; it is never raised)" % (pending.get("count"), len(pending["apps"])))
for a in pending["apps"]:
    if not os.path.isfile(os.path.join(root, a, "build.json")):
        bad.append("web-rollout-pending.json: %s has no build.json" % a)

for build_json in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
    if foreign(root, os.path.dirname(build_json)):
        continue
    config = json.load(open(build_json))
    web = config.get("web")
    if not isinstance(web, dict):
        if os.path.basename(os.path.dirname(build_json)) not in pending["apps"]:
            bad.append("%s/build.json declares no web.kind and is not in web-rollout-pending.json" % os.path.basename(os.path.dirname(build_json)))
        continue
    if os.path.basename(os.path.dirname(build_json)) in pending["apps"]:
        bad.append("%s declares web but is still in web-rollout-pending.json: remove it and lower count" % os.path.basename(os.path.dirname(build_json)))
    app = os.path.basename(os.path.dirname(build_json))
    # #2203 web.kind is MANDATORY on a web block: "wasm" (built and published when the app's
    # sources change), "none" (no wasm page; needs a `reason`), or the apk-manifest's public-host
    # declarations "container"/"webapp" (cloud-android-apk-manifest.sh), which ship nothing here.
    # "retired" is gone: an app either ships its wasm page or says why it does not.
    kind = web.get("kind") or ("wasm" if web.get("dir") else None)  # a block with a page dir and no kind is the original wasm declaration
    if kind not in ("wasm", "none", "container", "webapp"):
        bad.append("%s/build.json: web.kind is %r; it must be one of wasm, none, container, webapp (retired is removed)" % (app, kind))
        continue
    if kind == "none" and not str(web.get("reason", "")).strip():
        bad.append("%s/build.json: web.kind none needs a web.reason" % app)
        continue
    if kind != "wasm":
        continue
    # #2463 web.module: the app's own Kotlin Multiplatform module builds the page, as the WASM-MANAGED job of the app's own Ship
    # (cloud-android-wasm-inject.py below). No ship-<name>-wasm.yml: one left behind is deleted.
    if web.get("module"):
        if web.get("dir"):
            bad.append("%s/build.json: web.dir and web.module together: a page is built by one of them" % app)
            continue
        missing = [k for k in ("module", "host", "artifact", "gh_asset", "portal_slug", "entry") if not web.get(k)]
        if missing or not config.get("name"):
            bad.append("%s/build.json: web.module block needs %s" % (app, ", ".join(missing) or "name"))
            continue
        stale = os.path.join(root, "1_cicd/src/cicd/ship-%s-wasm.yml" % config["name"])
        if os.path.isfile(stale):
            os.remove(stale)
        continue
    if not os.path.isfile(template):
        bad.append("%s/build.json declares web but 1_cicd/src/templates/ship-wasm.yml.in is missing" % app)
        continue
    missing = [k for k in ("dir", "host", "artifact", "gh_asset", "portal_slug", "entry") if not web.get(k)]
    if not config.get("name"):
        missing.append("name")
    if missing:
        bad.append("%s/build.json: web block needs %s" % (app, ", ".join(missing)))
        continue
    if not os.path.isdir(os.path.join(root, app, web["dir"])):
        bad.append("%s/build.json: web.dir %r is not a directory" % (app, web["dir"]))
        continue
    paths = ["ab_cloud-libs-shared/web/**"]
    for lib in web_libs:
        if not os.path.isdir(os.path.join(root, "ab_cloud-libs-shared/libs", lib, "src/commonMain/kotlin")):
            bad.append("ab_cloud-libs-shared/web/web.json: libs names %r, which has no src/commonMain/kotlin" % lib)
        paths.append("ab_cloud-libs-shared/libs/%s/src/commonMain/**" % lib)
    # #2203 the page is the app: a change to the Android sources (app/) or the shared UI module (ui/)
    # rebuilds and republishes it, so the wasm cannot trail the app.
    # Only a page that declares web.parity (it renders the app's own screens) trails the app; the others
    # are standalone pages and an app edit must start exactly one ship (rebuild-scenarios, fan-out budget).
    # #2212 P3: every other wasm page also trails the app's sources, but NOT through push triggers: an app edit would start two
    # ships (APK + page), over the rebuild fan-out ceiling (one app edit = one ship; never raised). Those dirs are hashed by the
    # publish gate (deferred inputs) and a scheduled catch-up run (template cron) rebuilds a page whose app moved.
    catchup = []
    for sub in ("app", "ui"):
        if os.path.isdir(os.path.join(root, app, sub)):
            if web.get("parity"):
                paths.append("%s/%s/**" % (app, sub))
            else:
                catchup.append("%s/%s" % (app, sub))
    tests = ((config.get("tests") or {}).get("shell") or {}).get("dir")
    if tests and web.get("tester") and os.path.isfile(os.path.join(root, app, tests, web["tester"])):
        paths.append("%s/%s/%s" % (app, tests, web["tester"]))
    # web.inputs (#1367): files of the app that the page BAKES IN, watched and hashed like the page's own dir.
    # Cloud Me's page draws build.json::ui as its nav, so a nav edit there must rebuild and republish the page.
    for extra in web.get("inputs") or []:
        if not os.path.exists(os.path.join(root, app, extra)):
            bad.append("%s/build.json: web.inputs names %r, which does not exist" % (app, extra))
        paths.append("%s/%s" % (app, extra))
    wf = "1_cicd/src/cicd/ship-%s-wasm.yml" % config["name"]
    paths += [wf, "1_cicd/src/templates/ship-wasm.yml.in"]
    # What the publish gate HASHES: everything watched, as plain tree paths, plus the fleet manifest
    # the build bakes into the page (shared manifests are hashed into what reads them, never watched).
    hashed = ["%s/%s" % (app, web["dir"])] + [re.sub(r"/\*\*$", "", p) for p in paths] \
             + catchup + ["aa_cloud-superapp/data/constellation-fleet.json"]
    values = {
        "APP_DIR": app,
        "APP_NAME": config["name"],
        "WEB_INPUT_PATHS": "\n".join("          %s" % p for p in sorted(set(hashed))),
        "WEB_DIR": web["dir"],
        "BUILD_HOST": web["host"],
        "WASM_ASSET": web["gh_asset"],
        "PORTAL_SLUG": web["portal_slug"],
        "ENTRY": web["entry"],
        # web.gradle_extra: optional flags for the wasm build, e.g. " --refresh-dependencies" to step over a restored
        # Gradle cache that recorded a failed lookup (#876: cloud-drive). Empty for every app that does not set it.
        "GRADLE_EXTRA": web.get("gradle_extra", ""),
        "WEB_TRIGGER_PATHS": "\n".join('      - "%s"' % p for p in sorted(paths)),
    }
    text = open(template).read()
    for key, value in values.items():
        text = text.replace("@%s@" % key, value)
    leftover = sorted(set(re.findall(r"@[A-Z_]+@", text)))
    if leftover:
        bad.append("ship-wasm.yml.in: template placeholders with no value: %s" % " ".join(leftover))
        continue
    out = os.path.join(root, wf)
    if not os.path.exists(out) or open(out).read() != text:
        open(out, "w").write(text)

for b in bad:
    print("  " + b, file=sys.stderr)
sys.exit(1 if bad else 0)
PYWASM

# ── cicd: derive trigger paths from the data that declares them ─────
#
# on:push:paths was hand-maintained beside build.json, so it drifted silently
# and in the worst way: a workflow watching nothing real never runs and nobody
# gets an error. Three had already drifted when a check was added here -- two
# watching their own generated copy (self-triggering on unrelated commits),
# one watching a sibling repo a path filter can never see.
#
# Checking was not enough: the check told you a module-map dir was unwatched
# and then you hand-added it, which is the drift it was meant to end. Every
# dir the module map declares is now ADDED here automatically, and dead
# entries (paths no longer in the repo, and the workflow's own generated copy,
# which self-triggers on every unrelated commit that runs this generator) are
# dropped.
#
# It UNIONS rather than replaces, deliberately. A module map is a floor, not a
# ceiling: the fork apps have no `modules` block at all and re-point
# projectDir from settings.gradle.kts, and ab_cloud-libs-shared/lib-apks
# legitimately builds EVERY shared module — an input set no map expresses. A
# derivation that replaced the block silently deleted five real triggers from
# gallery on its first run, which is the exact failure mode (a workflow
# watching nothing real never runs and reports no error) this section exists
# to prevent.
#
# The publish gate then hashes THIS list rather than a second, parallel one —
# see cloud-android-source-identity.sh. Anything that can start a build is
# therefore also something the gate weighs, so the gate can never skip a
# rebuild that a real change triggered.
#
# ── guard triggers (#763) ──
# Every guard used to run on every push: a doc edit started 23 guard runs. The
# paths a guard reads are declared once, in 1_cicd/src/data/guard-triggers.json,
# and injected here BEFORE the sync below validates them. Refuses to generate
# while any push-triggered workflow is in neither list, so a new guard has to
# say whether it is narrowed. guard-trigger-coverage-guard.yml proves the lists
# against an strace of each guard.
log_step "inject guard triggers"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-guard-triggers.py" inject "$CLOUD_ANDROID_ROOT" || exit 1

# ── #796: each gradle root's slice of the fleet's debug-API port table ──
# ONE declaration (1_cicd/src/data/debug-ports.json) → <root>/debug-api.json
# for every root that compiles libs:devtools, read by its build.gradle. The
# table itself is no longer a compile input of every app; generated-up-to-date
# fails when a slice on disk is not what the table produces.
log_step "debug-api.json slices"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-mesh-slices-gen.py" "$CLOUD_ANDROID_ROOT" || exit 1

# ── #870: only runtime engines ship a Cloud-Lib-*.apk ──
log_step "lib-apks engines only"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-lib-apks-engines.py" sync "$CLOUD_ANDROID_ROOT" || exit 1

log_step "sync workflow triggers"
python3 - "$CLOUD_ANDROID_ROOT" <<'PYEOF' || exit 1
import glob, json, os, re, sys

root = sys.argv[1]
sys.path.insert(0, os.path.join(root, "1_cicd/src/scripts")); sys.dont_write_bytecode = True
from cloud_android_app_dirs import foreign  # noqa: E402
apps = {d for d in os.listdir(root)
        if os.path.exists(os.path.join(root, d, "build.json")) and not foreign(root, os.path.join(root, d))}
bad = []
pending = []   # (wf, name, text, lines, start, end, final, app) -- written after pass 2 (#836)

# ── #1783: a documentation-only edit in a shared lib STARTS no ship ──
# The publish identity already drops a lib's *.md (1_cicd/src/data/identity-exclusions.json:
# doc_globs under doc_glob_scope, except under doc_glob_keep_under, which can reach the APK),
# so such an edit could never publish NEW bytes. It still STARTED every consumer's ship -- the
# libs/core README edit caed6f1f started 45 -- and each started gate flushed whatever input
# change was pending since that app's last stamp (a hashed-but-unwatched workflow edit, #870):
# 16 apps published for a README. So the trigger says the same thing the identity says, from
# the same data file: after the positives, `!<scope>**/<doc glob>`, then each watched lib's
# assets/ and res/ re-included (GitHub applies paths in order, the last match wins), then the
# other `!` exclusions LAST (fleet-config.json sits under assets/). These entries are
# trigger-only: cloud-android-source-identity.sh skips any entry with a glob before its last
# segment, so adding them moves no identity.
_IDX = json.load(open(os.path.join(root, "1_cicd/src/data/identity-exclusions.json")))
DOC_SCOPE = _IDX.get("doc_glob_scope", "")
DOC_GLOBS = _IDX.get("doc_globs", [])
DOC_KEEP = [k.strip("/") for k in _IDX.get("doc_glob_keep_under", [])]

def trigger_only(e):
    return "*" in e.lstrip("!").rstrip("*").rstrip("/")

def doc_trigger(entries):
    pos = [e for e in entries if not e.startswith("!") and not trigger_only(e)]
    neg = [e for e in entries if e.startswith("!") and not trigger_only(e)]
    libs = [e[:-3] for e in pos if DOC_SCOPE and e.startswith(DOC_SCOPE) and e.endswith("/**")]
    if not libs or not DOC_GLOBS:
        return pos + neg
    return (pos + [f"!{DOC_SCOPE}**/{g}" for g in DOC_GLOBS]
            + [f"{l}/**/{k}/**" for l in libs for k in DOC_KEEP] + neg)

UNMANAGED_PATHS = set(json.load(open(os.path.join(root, "1_cicd/src/data/workflow-sources.json"))).get("paths_unmanaged", {}))
for wf in sorted(glob.glob(os.path.join(root, "1_cicd/src/cicd/*.yml"))):
    name = os.path.basename(wf)
    text = open(wf).read()
    lines = text.split("\n")
    start = next((i for i, l in enumerate(lines) if l.strip() == "paths:"), None)
    if start is None:
        continue
    if name in UNMANAGED_PATHS:
        continue   # workflow-sources.json::paths_unmanaged: a hand-written trigger the managed header would widen
    end = next((i for i in range(start + 1, len(lines))
                if lines[i].strip() and not lines[i].startswith("      ")), len(lines))

    entries = [m.group(1) for m in
               (re.match(r'^      - "([^"]+)"', l) for l in lines[start + 1:end]) if m]
    # #836: deferred inputs live as comment lines inside the managed fence; they
    # are entries all the same (a hand-kept one must survive the next run).
    entries += re.findall(r'^      #   input: "([^"]+)"\s*$', "\n".join(lines[start + 1:end]), re.M)

    # The app is the workflow's declared WORK_DIR, not its filename. Two lib
    # aggregators (ship-cloud-libs, ship-cloud-keyboard-libs) build a
    # directory under ab_cloud-libs-shared/ whose name does not match their
    # slug, and a slug match sent the derivation at the wrong build.json.
    m = re.search(r'^  WORK_DIR:\s*(\S+)\s*$', text, re.M)
    app = m.group(1) if m and os.path.exists(
        os.path.join(root, m.group(1), "build.json")) else None
    if not app:
        slug = re.sub(r"^(ship|test)-|\.yml$", "", name)
        app = next((a for a in apps if a.split("_", 1)[-1] == slug), None)
    if not app:
        # Not an app workflow (ship.yml, health.yml, ...) -- only validate.
        # The fixed DIRECTORY prefix must exist: `.github/workflows/ship-*.yml`
        # checks .github/workflows, not a file literally named `ship-`.
        for e in entries:
            segs = e.lstrip("!").split("/")
            base = "/".join(segs[:next((i for i, s in enumerate(segs) if re.search(r"[*?\[]", s)), len(segs))])
            if base and not os.path.exists(os.path.join(root, base)):
                bad.append(f"{name}: watches a path not in this repo: {e}")
        continue

    derived = [f"{app}/**"]
    config = json.load(open(os.path.join(root, app, "build.json")))
    modules = config.get("modules", {})
    if isinstance(modules, dict):
        for mod in modules.values():
            if not isinstance(mod, dict) or not mod.get("dir"):
                continue
            shared = os.path.normpath(os.path.join(app, mod["dir"]))
            if shared.startswith(app + os.sep):
                continue
            derived.append(shared + "/**")
    derived.append(f"1_cicd/src/cicd/{name}")

    # ── shared libs: the app's REAL inputs, and nothing else (#763) ──
    # cloud_android_lib_closure.inputs is the one answer to "which shared lib
    # directories can move this app's bytes" (dependency closure, module map,
    # by-reference sources); the mesh guard's G2 holds the workflow to the same
    # answer. Every input is watched, and a hand-kept entry naming a shared lib
    # that is NOT an input is dropped: before this, cloud-vault watched analytics,
    # browser and updater and compiled none of them, so a change to any of them
    # rebuilt vault and the publish gate (which hashes this list) republished it
    # with nothing in it. Only for consumers of the shared libs: the lib-APK
    # builders under ab_cloud-libs-shared build every module by scan.
    sys.path.insert(0, os.path.join(root, "1_cicd/src/scripts"))
    sys.dont_write_bytecode = True
    from cloud_android_lib_closure import inputs as lib_inputs, SHARED_LIBS
    lib_entry = re.compile(re.escape(SHARED_LIBS) + r"/([\w-]+)/")
    real = None
    if not app.startswith("ab_cloud-libs-shared" + os.sep):
        real = lib_inputs(root, app)
        derived += [f"{SHARED_LIBS}/{m}/**" for m in sorted(real)]

    # ── THE TESTER DIRECTORY IS WATCHED, AND DELIBERATELY NOT HASHED (#370) ──
    #
    # These are two different questions and they had one answer, which is why
    # this list used to carry `!{app}/{tests.shell.dir}/**`:
    #
    #   "should this start a run?"      YES. A tester edit must run that tester.
    #   "should this publish an APK?"   NO. A tester cannot change the bytes.
    #
    # The `!` answered both with NO, so editing a tester ran NOTHING: the one
    # pipeline that executes it was the one the edit could not reach, and an
    # agent who improved a tester got a green board for it. Twelve of the
    # thirty-one ship workflows were in that state.
    #
    # The `!` is gone and `{app}/**` — already derived above — carries the
    # trigger. The publish half is unchanged and now lives where its data
    # lives: cloud-android-source-identity.sh reads the SAME
    # build.json::tests.shell.dir field this loop reads and drops it from the
    # identity, so run 34850225588 (the SuperApp republished for a commit that
    # touched only aa_cloud-superapp/test/) stays fixed. Both sides still
    # derive from one declaration, so they cannot drift; what changed is that
    # the declaration, not the `!` marker, is the thing they share.
    #
    # The run a tester edit now starts is CHEAP, not a full ship: the testers
    # run in the workflow's FIRST step, before any JDK/SDK/gradle, and the
    # publish gate then sees an unmoved identity and skips every build and
    # publish step after it. That is the separate lightweight test-only
    # pipeline, obtained without a second workflow to keep in sync.
    # #876: a build.json `web` block means <app>/<web.dir> ships by its own workflow
    # (ship-<name>-wasm.yml), so the APK workflow must neither start on it nor hash it.
    # cloud-android-source-identity.sh honours the same `!` entry.
    excluded = ["!%s/%s/**" % (app, config["web"]["dir"])] if isinstance(config.get("web"), dict) and config["web"].get("dir") else []

    # ── #2208: <app>/.claude/** is tooling config (the Claude SoT refreshes repo-scoped settings.json copies into app folders), not app source ──
    # A `!` entry keeps it out of the push paths (a .claude-only change starts no ship) and the publish identity honours the same entry (it
    # drops the subtree from the hashed tree). The line carries the `# claude-excl` marker, which the identity drops from the workflow's own
    # hash, so adding it to the generated workflows republishes nothing. Replaces the `[skip ci]` workaround of the SoT tool.
    if name.startswith("ship-"):
        excluded.append("!%s/.claude/**" % app)

    # ── #1783 P1: a fleet manifest inside a watched static lib starts no app but its planners ──
    # fleet-config.json sits in libs/fleetconfig-model, which 42 apps compile, so one app's
    # declaration started all of them. rebuild-isolation.json::manifest_watchers names the only
    # workflows that may watch it; every other ship workflow that would match it carries a
    # `!` exclusion (GitHub applies it last; the publish identity honours it too and hashes the
    # app's slice of the manifest instead, cloud-android-fleet-slice.py).
    if name.startswith("ship-"):
        for _man, _who in json.load(open(os.path.join(root, "1_cicd/src/data/rebuild-isolation.json"))).get("manifest_watchers", {}).items():
            if app in _who:
                continue
            _pos = [e.rstrip("*").rstrip("/") for e in derived if e != f"{app}/**"]
            if any(_man == q or _man.startswith(q + "/") for q in _pos):
                excluded.append("!" + _man)

    # Hand-written entries survive unless they are dead (a path a filter can
    # never match) or the workflow's own generated copy. Exclusions are derived
    # in full above, never kept.
    kept = [e for e in entries
            if not e.startswith((".github/workflows/", "!"))
            and not trigger_only(e)
            and os.path.exists(os.path.join(root, e.split("*")[0].rstrip("/") or "."))
            and not (real is not None and lib_entry.match(e) and lib_entry.match(e).group(1) not in real)]
    for e in entries:
        if e not in kept and e not in excluded and not trigger_only(e) and not e.startswith("!" + DOC_SCOPE):
            print(f"  dropped {name}: {e}")

    # Exclusions LAST: GitHub applies paths in order, and a `!` entry only
    # removes what a positive entry BEFORE it matched.
    final = sorted(set(derived) | set(kept)) + excluded

    # The paths header is OURS, and OURS is now fenced (#483). The old engine
    # recognised its own header by exact text match against the CURRENT header
    # and emitted everything else as the author's, so the moment anyone re-worded
    # the header every old-wrapping line stopped matching, was reclassified as
    # authored, and was re-emitted below the new header forever. Recognition
    # after the fact cannot be made safe; explicit ownership markers can.
    # cloud_android_workflow_paths.py holds the header template and the fence
    # logic, and the regression tester (test-workflow-header-fence.test.sh)
    # drives that SAME module -- the code under test is the code that runs, for a
    # copy would drift the way the old header list did. Authored comments still
    # survive: anything after the END fence is carried through verbatim (the
    # ship-c3-morpheus.yml canary -- it lit up silently last time this was broken,
    # and a silent loss is worse than the drift this rewrite exists to fix).
    pending.append((wf, name, text, lines, start, end, final, app, len(entries)))

# ── #870: engine lib change -> its lib APK only; static lib change -> EVERY consumer ──
# (builds on #836.) The full list is still the app's build INPUT set -- the
# publish gate hashes all of it -- and what the app OWNS is watched per push:
#   watched   the app's own dirs, its fork/source engine script, its explicit_inputs
#             (1_cicd/src/data/rebuild-isolation.json), and EVERY STATIC shared lib it
#             compiles (any change in a lib it compiles is a change to what it ships:
#             an edit under libs:bottomnav alone once left Cloud Store unshipped until
#             it was dispatched by hand)
#   deferred  every ENGINE lib (shipped as its own Cloud-Lib APK, which apps bind at
#             runtime: an engine change starts no app), other apps' dirs, shared
#             manifests/data files and the workflow's own file -- comment lines inside
#             the managed fence. GitHub ignores them; the publish gate hashes them;
#             fleet-refresh.yml (schedule only) ships an app for a moved cross-app
#             source dir, never for an engine or manifest.
# ship-cloud-libs (the lib-APK builder) keeps every lib watched: one run that gates
# each engine APK on its own module dir only.
SPLIT_EXEMPT = {"ab_cloud-libs-shared/lib-apks"}
sys.path.insert(0, os.path.join(root, "1_cicd/src/scripts"))
sys.dont_write_bytecode = True  # importing the module must not drop a __pycache__ the generated-up-to-date guard flags
from cloud_android_workflow_paths import rewrite_paths_block, isolation, lib_apk_modules, refresh_input
iso = isolation(root)
engine_libs = lib_apk_modules(root)
import fnmatch as _fn

def owned(app, name, e):
    if e == app or e.startswith(app + "/"):
        return True
    if e in iso.get("explicit_inputs", {}).get(app, []):
        return True
    slug = re.sub(r"^ship-|\.yml$", "", name)
    return e.startswith("1_cicd/src/scripts/") and slug in e and any(_fn.fnmatchcase(e, g) for g in iso.get("own_extra_globs", []))

REFRESH_BEG = "  # ── MANAGED-REFRESH-TRIGGER (#836): fleet-refresh.yml dispatches this app ──"
for (wf, name, text, lines, start, end, final, app, n_entries) in pending:
    watched, deferred = final, []
    split = app not in SPLIT_EXEMPT and name.startswith("ship-")
    if name.startswith("ship-"):
        watched, deferred = [], []
        for e in final:
            mm = lib_entry.match(e)
            lib = mm.group(1) if mm else None
            if e == f"1_cicd/src/cicd/{name}":
                deferred.append(e)
            elif not split:
                watched.append(e)
            elif lib is not None:
                # a STATIC lib the app compiles is the app's own code: any change in it ships every consumer
                (watched if lib not in engine_libs else deferred).append(e)
            elif e.startswith("!") or owned(app, name, e):
                watched.append(e)   # `!` = the #876 web-dir exclusion: GitHub applies it only after the positives above
            else:
                deferred.append(e)
    if name.startswith("ship-"):
        watched = doc_trigger(watched)
    block = rewrite_paths_block(lines[start + 1:end], watched, app, deferred)
    out = lines[:start] + block + lines[end:]
    # repository_dispatch, injected right under `on:`, so the refresh can start
    # THIS app's ship as a push-equivalent run (it publishes and stamps; a
    # workflow_dispatch does neither without inputs every workflow spells differently).
    if split:
        try:
            i = out.index(REFRESH_BEG)
            del out[i:i + 3]
        except ValueError:
            pass
        on = next((i for i, l in enumerate(out) if l == "on:"), None)
        # #2304: reconcile-ships.yml dispatches any app its gate judges, so those get the trigger too
        gated = re.search(r'publish-gate\.sh check "?\$\{?WORK_DIR', "\n".join(out))
        if not gated and not any(refresh_input(root, d) for d in deferred):
            pass   # nothing the refresh or the reconcile would ever ship it for
        elif on is None:
            bad.append(f"{name}: no top-level `on:` to inject the refresh trigger under")
        else:
            out[on + 1:on + 1] = [REFRESH_BEG, "  repository_dispatch:",
                                  f"    types: [fleet-refresh-{app.replace('/', '-')}]"]
    new = "\n".join(out)
    if new != text:
        open(wf, "w").write(new)
        print(f"  synced {name}: {n_entries} → {len(watched)} push trigger paths, {len(deferred)} deferred")

for b in bad:
    print("  " + b, file=sys.stderr)
sys.exit(1 if bad else 0)
PYEOF

# ── cicd: a ship run that published nothing must not be green ──────
#
# The guard existed on ship-cloud-superapp ALONE, written after the 2026-09-05
# update deadlock, and was never generalised — so the other 27 ship workflows
# could each report success having published nothing, which is the failure the
# owner pays for most often: he installs, sees no change, and reports the
# FEATURE as broken.
#
# INJECTED, not hand-copied into 28 files. The condition that decides whether a
# leg was SELECTED to publish is the publish step's own `if:`, and it is carried
# across here verbatim. That is the whole point: hand-copying it would create a
# second answer to "was this app selected?", the two would drift, and the guard
# would start firing on runs where publishing nothing is correct — which is how
# a guard gets disabled within a day. This repository has already paid for two
# copies of one idea twice (#228, #209).
#
# The body lives in cloud-android-publish-guard.sh — ONE implementation, called
# by all of them.
#
# REFUSES TO GENERATE if a ship workflow runs the publish gate and no step in
# that job carries `id: publish`. A new ship workflow therefore cannot be added
# without answering the question, and `generated files are up to date` runs this
# on every push, so it cannot rot back out either.
log_step "inject the published-nothing guard"
python3 - "$CLOUD_ANDROID_ROOT" <<'PYGUARD' || exit 1
import glob, os, re, sys

root = sys.argv[1]
BEG = "      # ── MANAGED-PUBLISH-GUARD: injected by cloud-android-ship-repo-workflow-engine.sh ──"
END = "      # ── end MANAGED-PUBLISH-GUARD ──"
DOC = [
    "      # Runs on everything but a cancellation, and is HANDED the two facts it",
    "      # judges: the publish gate's own answer to \"did this source move?\", and the",
    "      # `id: publish` step's own `if:` rendered to true/false. Putting that `if:`",
    "      # on this step instead — the obvious generalisation — would stop the guard",
    "      # running in exactly the case it exists for, a publish skipped by its own",
    "      # condition. Copied verbatim from that step, so there is one copy in the",
    "      # file and the two cannot drift.",
    "      # Edit 1_cicd/src/scripts/cloud-android-publish-guard.sh, never this block.",
]
bad = []

def strip_managed(lines):
    out, i = [], 0
    while i < len(lines):
        if lines[i] == BEG:
            while i < len(lines) and lines[i] != END:
                i += 1
            i += 1                                    # past END
            if i < len(lines) and lines[i].strip() == "":
                i += 1                                # and its trailing blank
            while out and out[-1].strip() == "":
                out.pop()                             # and its leading blank
            continue
        out.append(lines[i]); i += 1
    return out

for wf in sorted(glob.glob(os.path.join(root, "1_cicd/src/cicd/ship-*.yml"))):
    name = os.path.basename(wf)
    text = open(wf).read()
    lines = strip_managed(text.split("\n"))

    marks = [i for i, l in enumerate(lines) if l == "        id: publish"]
    if not marks:
        # Only workflows that actually gate a publish owe a guard. A workflow
        # with no publish gate publishes nothing this can be asserted about.
        if "cloud-android-publish-gate.sh check" in text:
            bad.append("%s: runs the publish gate but no step carries `id: publish`"
                       " -- the published-nothing guard would have no subject" % name)
        new = "\n".join(lines)
        if new != text:
            open(wf, "w").write(new)
        continue

    for m in reversed(marks):                          # back to front: indices hold
        start = m
        while start >= 0 and not lines[start].startswith("      - "):
            start -= 1
        if start < 0:
            bad.append("%s: `id: publish` outside any step" % name); continue

        end = start + 1
        while end < len(lines) and (lines[end].strip() == ""
                                    or lines[end].startswith("        ")):
            end += 1
        while end > start + 1 and lines[end - 1].strip() == "":
            end -= 1

        cond = "true"
        for j in range(start + 1, end):
            if not lines[j].startswith("        if:"):
                continue
            # A wrapped `if:` cannot be carried across by this line-based
            # rewrite, and half a condition is worse than none. Refuse.
            if j + 1 < end and lines[j + 1].startswith("          "):
                bad.append("%s: the `id: publish` step's `if:` spans several lines;"
                           " put it on one line so the guard can carry it verbatim" % name)
                cond = None
                break
            v = lines[j].split("if:", 1)[1].strip()
            if v.startswith("${{") and v.endswith("}}"):
                v = v[3:-2].strip()
            # A status-check function is legal ONLY inside an `if:`. This
            # condition is HANDED to the guard as an argument, and GitHub
            # refuses to parse a workflow that calls one anywhere else -- it
            # then reports the run under the FILENAME instead of the workflow
            # name, which is how six ship workflows silently stopped existing
            # on 2026-09-10. Refusing here is the only place that can be caught
            # before a push. `success()` is also redundant: GitHub applies it
            # implicitly to any `if:` that names no status function, so
            # deleting it changes nothing about when the publish runs.
            if re.search(r"\b(success|failure|cancelled|always)\(\)", v):
                bad.append("%s: the `id: publish` step's `if:` calls a status function"
                           " (%s). It is redundant -- GitHub adds success() implicitly --"
                           " and it makes this workflow unparseable once the guard is"
                           " handed the expression. Remove it." % (name, v))
                cond = None
                break
            cond = v
            break
        if cond is None:
            continue

        # The gate's answer, but ONLY where a gate exists. A ship workflow with
        # no gate at all (ship-garmin-watchface) defines no step with
        # `id: gate`, and a reference to a step that is not there renders as an
        # empty string that reads like an answer. publish-gate-blast-radius
        # already forbids exactly that, fleet-wide, and caught this. Where there
        # is no gate, the literal `false` is the truthful value: no gate skipped
        # this application, because there is no gate.
        jstart = 0
        for j in range(start, -1, -1):
            if re.match(r"^  [A-Za-z_][A-Za-z0-9_-]*:\s*$", lines[j]):
                jstart = j; break
        jend = len(lines)
        for j in range(start + 1, len(lines)):
            if re.match(r"^  [A-Za-z_][A-Za-z0-9_-]*:\s*$", lines[j]):
                jend = j; break
        gate = ("${{ steps.gate.outputs.skip }}"
                if any(l == "        id: gate" for l in lines[jstart:jend]) else "false")

        app = re.sub(r"^ship-|\.yml$", "", name)
        for j in range(start, -1, -1):
            mo = re.match(r"^\s*WORK_DIR:\s*(\S+)\s*$", lines[j])
            if mo:
                app = mo.group(1); break

        # #1783: the ABI part of the publish condition says whether THIS leg feeds the release at all.
        # Rendered only where the condition has one; every other workflow keeps the five-argument form.
        mabi = re.search(r"matrix(?:\.\w+)*\.abi\s*==\s*'[^']+'", cond)
        feeds = (' "${{ %s }}"' % mabi.group(0)) if mabi else ""
        # Both ABI legs resolve one <asset>.source unless build.json::release.variants splits it, so only the
        # leg that feeds the release may stamp it: the other would write its identity over an asset it never built.
        for j in range(end, jend):
            if mabi and 'cloud-android-publish-gate.sh stamp "$WORK_DIR"' in lines[j]:
                k = j - 1
                while k > end and not lines[k].startswith("        if:"):
                    k -= 1
                v = lines[k].split("if:", 1)[-1].strip()
                if v.startswith("${{") and v.endswith("}}"):
                    v = v[3:-2].strip()
                if not lines[k].startswith("        if:"):
                    bad.append("%s: the .source stamp step has no `if:`" % name)
                elif mabi.group(0) not in v:
                    lines[k] = "        if: ${{ %s && %s }}" % ("(%s)" % v if "||" in v else v, mabi.group(0))
        guard = ["", BEG] + DOC + [
            "      - name: A run that published nothing must not be green",
            "        if: ${{ !cancelled() }}",
            "        run: sh 1_cicd/dist/scripts/cloud-android-publish-guard.sh"
            ' "%s" "${{ steps.publish.outcome }}" "%s"'
            ' "${{ %s }}" "${{ github.event_name }}"%s' % (app, gate, cond, feeds),
            END,
            "",
        ]
        lines[end:end] = guard

    new = "\n".join(lines)
    if new != text:
        open(wf, "w").write(new)
        print("  guarded %s" % name)

for b in bad:
    print("  " + b, file=sys.stderr)
sys.exit(1 if bad else 0)
PYGUARD

# ── 16 KB page-size guard ──────────────────────────────────────────
# Before every ship workflow's APK upload: the built APK's arm64-v8a/x86_64
# native libs must be 16 KB LOAD-aligned and stored at 16 KB zip offsets
# (cloud-android-page-size-guard.py, policy 1_cicd/src/data/page-size-guard.json),
# preceded by the guard's mutation test. The phone found cloud-drive's 4 KB
# libaums libs before CI did. generated-up-to-date runs the `check` mode.
log_step "inject the 16 KB page-size guard"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-page-size-inject.py" inject "$CLOUD_ANDROID_ROOT" || exit 1

# ── #2049 fleet version guard ─────────────────────────────────────
# Before every ship workflow's APK upload (right above the page-size guard): the built APK
# declares a semantic versionName on the fleet rule and its versionCode is greater than the
# published one (cloud-android-version-guard.py, rule 1_cicd/src/data/version-floor.json::rule),
# preceded by the guard's mutation test. generated-up-to-date runs the `check` mode.
log_step "inject the fleet version guard"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-version-guard-inject.py" inject "$CLOUD_ANDROID_ROOT" || exit 1

# ── gradle cache hygiene ──────────────────────────────────────────
# After every setup-gradle step: a gradle shim that retries a failed dependency
# resolution once with --refresh-dependencies and, if it fails again, deletes the
# resolution metadata so setup-gradle's post step cannot save a failed lookup
# into the CI cache (Maven Central 429 poisoned calc, then store x86_64). Every
# workflow gets it on generation; generated-up-to-date runs the `check` mode.
log_step "inject gradle cache hygiene"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-gradle-cache-hygiene.py" inject "$CLOUD_ANDROID_ROOT" || exit 1

# ── Robolectric android-all cache (#2024) ─────────────────────────
# Before every ship workflow's JVM unit-test step: restore ~/.m2/repository/org/robolectric
# (the android-all jars Robolectric downloads from Maven Central at TEST time, which no
# other cache holds). A 429 there failed the SuperApp arm64 ship four times on 2026-12-02.
# Every ship workflow gets it on generation; generated-up-to-date runs the `check` mode.
log_step "inject the Robolectric android-all cache"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-robolectric-cache.py" inject "$CLOUD_ANDROID_ROOT" || exit 1

# ── #2208 P1c pre-build lint ──────────────────────────────────────
# The fenced lint job (1_cicd/src/templates/_lint.yml.in) in front of every ship workflow named in
# lint-fleet.json::rollout.android, plus the `needs: [lint]  # lint-managed` line of its build job. Both are
# dropped from the publish identity, so this republishes nothing. Last, so it sees every other injection.
log_step "inject the pre-build lint"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-lint-inject.py" inject "$CLOUD_ANDROID_ROOT" || exit 1

# ── #2463 the wasm job of an app whose own module builds its page ──
# After the lint: the job needs the lint jobs by name. The WASM-MANAGED fence is dropped from the publish identity.
log_step "inject the wasm jobs (build.json::web.module)"
PYTHONDONTWRITEBYTECODE=1 python3 "$CICD_SRC/scripts/cloud-android-wasm-inject.py" inject "$CLOUD_ANDROID_ROOT" || exit 1

# ── the test-coverage inventory, as data ──────────────────────────
#
# DERIVED from the whole tree by 1_cicd/src/scripts/cloud-android-test-coverage-gen.py,
# which owns the WHY and the refusals. It lives in a file of its own, and
# ./build.sh test-coverage runs it alone, because its inputs are every app's
# test directory rather than anything under 1_cicd: the commit that makes this
# artefact stale is a commit that adds a tester, and its author must be able to
# refresh it without running this engine over the entire dist tree.
log_step "test-coverage inventory"
python3 "$CICD_SRC/scripts/cloud-android-test-coverage-gen.py" "$CLOUD_ANDROID_ROOT" || exit 1

# ── cicd: copy YAMLs → dist/cicd then into .github/workflows ───────
log_step "dist/cicd → .github/workflows"
mkdir -p "$CLOUD_ANDROID_ROOT/.github/workflows"
for f in "$CICD_SRC/cicd/"*.yml; do
    [ -e "$f" ] || continue
    base=$(basename "$f")
    cp "$f" "$CICD_DIST/cicd/$base"
    cp "$f" "$CLOUD_ANDROID_ROOT/.github/workflows/$base"
done

# ── name an orphaned workflow; do not delete it ────────────────────
#
# The prune above deliberately stops at dist/, because "a workflow can
# legitimately live in .github/workflows without a source in this tier and
# deleting a live one is not a generator's call". That stays true. What was
# missing is that the same policy makes a RENAME silent: renaming
# ship-cloud-sheets.yml to ship-cloud-office.yml pruned the dist twin and left
# .github/workflows/ship-cloud-sheets.yml behind, still triggering on
# `ac_cloud-sheets/**` — a path that no longer exists. GitHub keeps running it,
# it can never go green again, and nothing in this generator's output mentioned
# it. The stale file is a permanent red for whoever pushes next, who did not
# rename anything.
#
# So: FAIL (#2132, owner order: every workflow has a source), never remove. A source-less workflow that is intentional (
# enhance-silence-guard.yml, ship-superapp-data-regen.yml) is listed once per
# run and ignored; one that is residue from a rename is listed the same way and
# is then obvious. Deleting it is still a human's `git rm`, deliberately.
python3 "$CICD_SRC/scripts/cloud-android-workflow-source-guard.py" "$CLOUD_ANDROID_ROOT" || exit 1

# scripts folder for GHA (symlink inside .github/workflows)
[ -e "$CLOUD_ANDROID_ROOT/.github/workflows/scripts" ] || \
    ln -sf ../../1_cicd/dist/scripts "$CLOUD_ANDROID_ROOT/.github/workflows/scripts"

# ── actions: composite actions ─────────────────────────────────────
log_step "dist/actions → .github/actions"
mkdir -p "$CLOUD_ANDROID_ROOT/.github/actions"
if [ -d "$CICD_SRC/actions" ]; then
    cp -r "$CICD_SRC/actions/"* "$CICD_DIST/actions/" 2>/dev/null || true
    cp -r "$CICD_SRC/actions/"* "$CLOUD_ANDROID_ROOT/.github/actions/" 2>/dev/null || true
fi

# ── hooks: copied + chmodded ───────────────────────────────────────
log_step "dist/hooks"
for f in "$GIT_SRC/hooks/"*; do
    [ -e "$f" ] || continue
    base=$(basename "$f")
    cp "$f" "$GIT_DIST/hooks/$base"
    chmod +x "$GIT_DIST/hooks/$base"
done

# ── root dotfiles: gitmodules / gitignore / gitattributes / LICENSE ─
# git reads these three out of the WORKING TREE, so each is written to the git
# tier's dist and then copied to the repo root. gitconfig below is the one
# exception — it is included from .git/config instead, and a .gitconfig at a
# repo root would mean nothing to git at all.
log_step "_dotfiles/git/dist & repo-root dotfiles"
for _f in gitmodules gitignore gitattributes; do
    [ -f "$GIT_SRC/$_f" ] || continue
    cp "$GIT_SRC/$_f" "$GIT_DIST/.$_f"
    cp "$GIT_SRC/$_f" "$CLOUD_ANDROID_ROOT/.$_f"
done
# gitmodules also keeps its legacy dist/modules/ copy: the ship workflows read
# it from there.
[ -f "$GIT_SRC/gitmodules" ] && cp "$GIT_SRC/gitmodules" "$GIT_DIST/modules/gitmodules"
# LICENSE is copied VERBATIM — GitHub's licence detector and SPDX scanners
# match on the text, and a generated-file banner breaks them.
if [ -f "$GIT_SRC/LICENSE" ]; then
    cp "$GIT_SRC/LICENSE" "$GIT_DIST/LICENSE"
    cp "$GIT_SRC/LICENSE" "$CLOUD_ANDROID_ROOT/LICENSE"
fi
unset _f
if [ -f "$GIT_SRC/gitconfig" ]; then
    cp "$GIT_SRC/gitconfig" "$GIT_DIST/gitconfig"
    # Deploy via .git/config [include] + reconcile shadow keys.
    _gc_section=""
    while IFS= read -r line; do
        case "$line" in
            \[*\])
                _gc_section=$(printf '%s' "$line" | sed 's/^\[\([^]]*\)\]$/\1/' | tr '[:upper:]' '[:lower:]')
                ;;
            *=*)
                [ -z "$_gc_section" ] && continue
                _gc_key=$(printf '%s' "$line" | sed -n 's/^[[:space:]]*\([a-zA-Z][a-zA-Z0-9]*\)[[:space:]]*=.*/\1/p' | tr '[:upper:]' '[:lower:]')
                [ -n "$_gc_key" ] && git -C "$CLOUD_ANDROID_ROOT" config --local --unset "${_gc_section}.${_gc_key}" 2>/dev/null || true
                ;;
        esac
    done < "$GIT_DIST/gitconfig"
    unset _gc_section _gc_key
    git -C "$CLOUD_ANDROID_ROOT" config --local include.path ../_dotfiles/git/dist/gitconfig 2>/dev/null || true
fi

log_info "Workflow build complete. Tier dists under _dotfiles/git/, _dotfiles/apps/, 1_cicd/"

# ── dotfiles ────────────────────────────────────────────────────────────────
# src/apps/<tool>/ → dist/dotfiles/<tool>/ → <repo>/<target>/, plus
# root_targets for single files at the repo root (.mcp.json). Same module every
# repo under cloud carries.
if [ -d "$APPS_SRC" ]; then
    sh "$LIB_SRC/deploy-dotfiles.sh" "$APPS_SRC" "$APPS_DIST/dotfiles" "$CLOUD_ANDROID_ROOT"
fi
