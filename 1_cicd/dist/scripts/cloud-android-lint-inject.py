# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-lint-inject.py ───
#!/usr/bin/env python3
"""cloud-android-lint-inject -- #2208 P1c: put the pre-build lint job in front of every rolled-out ship workflow.

  cloud-android-lint-inject.py inject <repo-root>   rewrite 1_cicd/src/cicd/ship-*.yml
  cloud-android-lint-inject.py check  <repo-root>   exit 1 if any would change

Called by cloud-android-ship-repo-workflow-engine.sh. DECLARATION 1_cicd/src/data/lint-fleet.json::rollout.android, the ship
workflow files that get the lint (slowest first); a workflow not listed is stripped of it. The ONE template is
1_cicd/src/templates/_lint.yml.in (the fenced job); every root of a build job's needs chain (the build job itself when it has no `needs:`) gets
`    needs: [lint]  # lint-managed` under its key. Both are dropped from the publish identity (cloud-android-source-identity.sh
hashes the workflow without them), so the injection republishes nothing. 
"""
import glob, importlib.util, json, os, re, sys, yaml

BEG = "  # ── LINT-MANAGED"
END = "  # ── end LINT-MANAGED ──"
COMPILE = """  # compile has its OWN job, parallel to the style lint: each gates the build under its own 8-minute cap
  lint_compile:
    name: "Pre-build compile: @@APP@@"
    runs-on: ubuntu-latest
    timeout-minutes: @@CAP@@
    steps:
      - name: Checkout
        uses: actions/checkout@v4
      - name: Checkout private fleet data
        uses: ./.github/actions/fleet-private
        with:
          token: ${{ secrets.ANDROID_SIGNING_VAULT_TOKEN }}
      - name: Android build environment (JDK, SDK, build tool with cache; throwaway keystore, nothing is signed)
        uses: ./.github/actions/android-compile-env
        with:
          app: @@APP@@
      - name: Compile the sources before the build (debug sources with the build cache; an error costs minutes here, not the whole build)
        env:
          GH_TOKEN: ${{ secrets.GITHUB_TOKEN }}
          GITHUB_TOKEN: ${{ secrets.BITWARDEN_PACKAGES_TOKEN || secrets.GITHUB_TOKEN }}
          GITHUB_ACTOR: ${{ github.actor }}
        run: sh 1_cicd/src/scripts/cloud-android-prebuild-compile.sh @@APP@@
"""
LINTJOB = """  lint_android:
    name: "Pre-build Android Lint: @@APP@@"
    runs-on: ubuntu-latest
    timeout-minutes: 8
    steps:
      - name: Checkout
        uses: actions/checkout@v4
      - name: Checkout private fleet data
        uses: ./.github/actions/fleet-private
        with:
          token: ${{ secrets.ANDROID_SIGNING_VAULT_TOKEN }}
      - name: Android build environment (JDK, SDK, build tool with cache; throwaway keystore)
        uses: ./.github/actions/android-compile-env
        with:
          app: @@APP@@
      - name: lintDebug against the checked-in shrink-only baseline (1_cicd/src/data/lint-baselines, lint-android-ceiling.json)
        env:
          GH_TOKEN: ${{ secrets.GITHUB_TOKEN }}
          GITHUB_TOKEN: ${{ secrets.BITWARDEN_PACKAGES_TOKEN || secrets.GITHUB_TOKEN }}
        run: sh 1_cicd/src/scripts/cloud-android-prebuild-lint-android.sh @@APP@@
"""
JSJOB = """  lint_js:
    name: "Pre-build JS/TS lint: @@APP@@"
    runs-on: ubuntu-latest
    timeout-minutes: 8
    steps:
      - name: Checkout
        uses: actions/checkout@v4
      - name: Checkout private fleet data
        uses: ./.github/actions/fleet-private
        with:
          token: ${{ secrets.ANDROID_SIGNING_VAULT_TOKEN }}
      - uses: actions/setup-node@v4
        with:
          node-version: 22
      - name: The pinned JS/TS lint tool over the app, against the shrink-only baseline (1_cicd/src/data/lint-js-baseline.json)
        run: sh 1_cicd/src/scripts/cloud-android-prebuild-js-lint.sh @@APP@@
"""
LIBSJOB = """  # per-lib Android Lint of the shared libs (lint-compile.json::lintlibs): only the batches whose libs this push changed
  lint_libs_plan:
    name: "Pre-build lint libs: which batches"
    runs-on: ubuntu-latest
    timeout-minutes: 3
    outputs:
      list: ${{ steps.plan.outputs.list }}
    steps:
      - name: Checkout
        uses: actions/checkout@v4
        with:
          fetch-depth: 0
      - name: Checkout private fleet data
        uses: ./.github/actions/fleet-private
        with:
          token: ${{ secrets.ANDROID_SIGNING_VAULT_TOKEN }}
      - id: plan
        run: sh 1_cicd/src/scripts/cloud-android-prebuild-lint-libs.sh --plan "${{ github.event.before }}"
  lint_libs:
    needs: [lint_libs_plan]
    name: "Pre-build Android Lint libs: ${{ matrix.batch }}"
    runs-on: ubuntu-latest
    timeout-minutes: 8
    strategy:
      fail-fast: false
      matrix:
        batch: ${{ fromJSON(needs.lint_libs_plan.outputs.list) }}
    steps:
      - name: Checkout
        if: matrix.batch != 'none'
        uses: actions/checkout@v4
      - name: Checkout private fleet data
        if: matrix.batch != 'none'
        uses: ./.github/actions/fleet-private
        with:
          token: ${{ secrets.ANDROID_SIGNING_VAULT_TOKEN }}
      - name: The root app's build environment
        if: matrix.batch != 'none'
        id: root
        run: echo "app=$(jq -r --arg b "${{ matrix.batch }}" '.lintlibs.batches[$b].root' 1_cicd/src/data/lint-compile.json)" >> "$GITHUB_OUTPUT"
      - name: Android build environment (JDK, SDK, build tool with cache; throwaway keystore)
        if: matrix.batch != 'none'
        uses: ./.github/actions/android-compile-env
        with:
          app: ${{ steps.root.outputs.app }}
      - name: Restore the lib lint build cache
        if: matrix.batch != 'none'
        id: lintcache
        uses: actions/cache/restore@v4
        with:
          path: /home/runner/lint-libs-build-cache
          key: lint-libs-bc-${{ matrix.batch }}-${{ hashFiles('ab_cloud-libs-shared/libs/**', '1_cicd/src/gradle/lint-android.*') }}
          restore-keys: lint-libs-bc-${{ matrix.batch }}-
      - name: lintDebug of the batch's libs against their baselines
        if: matrix.batch != 'none'
        env:
          LINT_LIBS_BUILD_CACHE: /home/runner/lint-libs-build-cache
          GH_TOKEN: ${{ secrets.GITHUB_TOKEN }}
          GITHUB_TOKEN: ${{ secrets.BITWARDEN_PACKAGES_TOKEN || secrets.GITHUB_TOKEN }}
        run: sh 1_cicd/src/scripts/cloud-android-prebuild-lint-libs.sh "${{ matrix.batch }}"
"""
NEEDS = "    needs: [lint]  # lint-managed"
# #2317 the wave gate: a push that starts more app ships than the fan-out budget starts none of them here (the dispatcher,
# reconcile-ships.yml, ships them in waves). Inside the LINT fence, so it moves no publish identity; every lint root is gated
# and the build job is downstream of them. lint_libs is one workflow's own job and stays ungated.
WAVE = """  wave:
    name: "Wave gate: @@APP@@"
    runs-on: ubuntu-latest
    timeout-minutes: 8
    outputs:
      go: ${{ github.event_name != 'push' && 'true' || steps.hold.outputs.go }}
    steps:
      - name: Checkout the CI sources with history
        if: github.event_name == 'push'
        uses: actions/checkout@v4
        with:
          fetch-depth: 0
          filter: blob:none
          sparse-checkout: 1_cicd
      - id: hold
        name: Does this push start more app ships than the budget
        if: github.event_name == 'push'
        env:
          BEFORE: ${{ github.event.before }}
        run: |
          if git cat-file -e "$BEFORE^{commit}" 2>/dev/null; then R="$BEFORE..$GITHUB_SHA"; else R="$GITHUB_SHA^..$GITHUB_SHA"; fi
          python3 1_cicd/src/scripts/cloud-android-ship-reconcile.py hold --range "$R"
"""
GATED = ("lint", "lint_compile", "lint_js", "lint_android")
GATE = ["    needs: [wave]", "    if: needs.wave.outputs.go == 'true'"]


def queueable(root):
    """The ship workflows the wave dispatcher can queue (the same predicate it uses)."""
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    spec = importlib.util.spec_from_file_location("ship_reconcile", os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                                                                "cloud-android-ship-reconcile.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return {s[1] for s in mod.ships(root)}


def strip(lines):
    out, i = [], 0
    while i < len(lines):
        if lines[i].lstrip().startswith(BEG.lstrip()):
            while i < len(lines) and not lines[i].lstrip().startswith(END.lstrip()):
                i += 1
            i += 1
            continue
        if lines[i].rstrip().endswith("# lint-managed"):
            i += 1
            continue
        out.append(lines[i]); i += 1
    return out


def need_list(v):
    return [v] if isinstance(v, str) else list(v or [])


def build_jobs(cfg, text):
    """The jobs that get `needs: [lint]`: every ROOT (a job with no `needs`) of a build job's needs chain, the build job itself
    when it is one. Everything downstream is then gated transitively; a job with no link to a build job is left alone."""
    mark = re.compile("|".join(cfg["build_markers"]), re.I)
    jobs = (yaml.safe_load(text) or {}).get("jobs") or {}
    roots = set()

    def walk(j, seen):
        n = need_list(jobs[j].get("needs"))
        if not n:
            roots.add(j)
        for x in n:
            if x in jobs and x not in seen:
                seen.add(x); walk(x, seen)
    for j, v in jobs.items():
        if mark.search(yaml.dump(v)) or re.search(cfg["build_job_id_re"], j):
            walk(j, {j})
    return sorted(roots)


def vault_block(root, cfg, name, lines):
    """The sparse vault-contract checkout, in front of the step that runs the shell testers (lint-fleet.json::vault_schema)."""
    if name not in cfg.get("vault_schema", []):
        return lines
    block = open(os.path.join(root, "1_cicd/src/templates/_vault-schema.yml.in")).read().rstrip("\n").split("\n")
    out = []
    for i, l in enumerate(lines):
        if re.match(r"^      - name: ", l):
            # the step is the one whose `run:` holds the shell-tester engine call
            j = i + 1
            while j < len(lines) and not re.match(r"^      - ", lines[j]) and not re.match(r"^  \S", lines[j]):
                if "cloud-android-test-engine.sh shell" in lines[j]:
                    out += block
                    block = []
                    break
                j += 1
        out.append(l)
    return out


def render(root, cfg, tmpl, name, lines):
    base = strip(lines)
    wfonly = name in cfg["rollout"].get("workflow", [])
    if wfonly:
        tmpl = open(os.path.join(root, "1_cicd/src/templates/_lint-wf.yml.in")).read()
    elif name not in cfg["rollout"]["android"]:
        return base
    text = "\n".join(base) + "\n"
    ids = build_jobs(cfg, text)
    if not ids or "lint" in ((yaml.safe_load(text) or {}).get("jobs") or {}):
        return base
    app = (re.search(r"^  WORK_DIR: (\S+)", text, re.M) or [0, name])[1]
    if wfonly:
        app = name  # no app key: no compile, JS or lintDebug job for a workflow-only lint
    comp = ""
    jobs = ["lint"]
    if app in cfg.get("compile", {}).get("android", {}):
        cap = (cfg.get("compile_timeout_minutes") or {}).get(app, 8)
        comp = COMPILE.replace("@@APP@@", app).replace("@@CAP@@", str(cap))
        jobs.append("lint_compile")
    tmpl = tmpl.replace("@@COMPILE@@\n", comp)
    js = ""
    if app in cfg.get("js", {}):
        js = JSJOB.replace("@@APP@@", app)
        jobs.append("lint_js")
    lj = ""
    if app in (cfg.get("lintdebug") or {}).get("android", []):
        lj = LINTJOB.replace("@@APP@@", app)
        jobs.append("lint_android")
    if name == (cfg.get("lintlibs") or {}).get("gate"):
        lj += LIBSJOB
        jobs.append("lint_libs")
    needs = "    needs: [%s]  # lint-managed" % ", ".join(jobs)
    tmpl = tmpl.replace("@@LINTJOB@@\n", lj)
    tmpl = tmpl.replace("@@JSJOB@@\n", js)
    block = tmpl.replace("@@APP@@", app).replace("@@WORKFLOW@@", "1_cicd/src/cicd/" + name).rstrip("\n").split("\n")
    if name in cfg.get("queueable", ()):
        gated = []
        for l in block:
            m = re.match(r"^  (\S+):\s*$", l)
            gated.append(l)
            if l.startswith(BEG):
                gated += WAVE.replace("@@APP@@", app).rstrip("\n").split("\n")
            if m and m.group(1) in GATED:
                gated += GATE
        block = gated
    out = []
    for l in base:
        out.append(l)
        if l == "jobs:" and block:
            out += block; block = None
        else:
            m = re.match(r"^  (\S+):\s*$", l)
            if m and m.group(1) in ids:
                out.append(needs)
    return out


def main(a):
    if len(a) != 2 or a[0] not in ("inject", "check"):
        print(__doc__); return 2
    root = a[1]
    cfg = json.load(open(os.path.join(root, "1_cicd/src/data/lint-fleet.json")))
    jp = os.path.join(root, "1_cicd/src/data/lint-js-rollout.json")
    if os.path.exists(jp):
        cfg.update(json.load(open(jp)))
    cp = os.path.join(root, "1_cicd/src/data/lint-compile.json")
    if os.path.exists(cp):
        cfg.update(json.load(open(cp)))
    tmpl = open(os.path.join(root, "1_cicd/src/templates/_lint.yml.in")).read()
    cfg["queueable"] = queueable(root)
    bad = 0
    files = set(glob.glob(os.path.join(root, "1_cicd/src/cicd/ship-*.yml")))
    files |= {os.path.join(root, "1_cicd/src/cicd", w) for w in cfg["rollout"].get("workflow", [])}
    for f in sorted(files):
        old = open(f).read()
        _l = render(root, cfg, tmpl, os.path.basename(f), old.split("\n")[:-1] if old.endswith("\n") else old.split("\n"))
        new = "\n".join(vault_block(root, cfg, os.path.basename(f), _l)) + "\n"
        if new != old:
            if a[0] == "check":
                print("lint inject: %s would change" % os.path.basename(f)); bad = 1
            else:
                open(f, "w").write(new)
    return bad


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
