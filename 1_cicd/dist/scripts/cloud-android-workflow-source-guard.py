# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-workflow-source-guard.py ───
#!/usr/bin/env python3
"""Workflow source guard: every .github/workflows/*.yml is generated from 1_cicd/src/cicd/<name>.

Usage: cloud-android-workflow-source-guard.py [ROOT]
Policy: 1_cicd/src/data/workflow-sources.json (no_source, paths_unmanaged; each entry has a reason).
  S1 a workflow in .github/workflows has no source in 1_cicd/src/cicd and is not in no_source;
  S2 a no_source entry that is stale: the workflow has a source, or is not in .github/workflows;
  S3 a no_source or paths_unmanaged entry without a reason;
  S4 a paths_unmanaged entry whose source is missing.
Exit 1 on any finding. The generator runs this after it copies the sources, so an orphan fails the build.
"""
import glob
import json
import os
import sys

root = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else ".")
pol = json.load(open(os.path.join(root, "1_cicd/src/data/workflow-sources.json")))
gh = {os.path.basename(p) for p in glob.glob(os.path.join(root, ".github/workflows/*.yml"))}
src = {os.path.basename(p) for p in glob.glob(os.path.join(root, "1_cicd/src/cicd/*.yml"))}
no_source = pol.get("no_source", {})
unmanaged = pol.get("paths_unmanaged", {})
bad = []
for n in sorted(gh - src - set(no_source)):
    bad.append("S1 .github/workflows/%s has no 1_cicd/src/cicd/%s: give it a source (copy it there), or list it in workflow-sources.json::no_source with a reason, or git rm it if it is residue" % (n, n))
for n, why in sorted(no_source.items()):
    if n in src:
        bad.append("S2 no_source %s: it has a source now, drop the entry" % n)
    elif n not in gh:
        bad.append("S2 no_source %s: not in .github/workflows, drop the entry" % n)
    if not str(why).strip():
        bad.append("S3 no_source %s: no reason" % n)
for n, why in sorted(unmanaged.items()):
    if n not in src:
        bad.append("S4 paths_unmanaged %s: no source in 1_cicd/src/cicd" % n)
    if not str(why).strip():
        bad.append("S3 paths_unmanaged %s: no reason" % n)
for b in bad:
    print("  " + b, file=sys.stderr)
print("workflow source guard: %s (%d workflow(s), %d sourced, %d exempt)" % ("FAIL, %d finding(s)" % len(bad) if bad else "OK", len(gh), len(gh & src), len(no_source)))
sys.exit(1 if bad else 0)
