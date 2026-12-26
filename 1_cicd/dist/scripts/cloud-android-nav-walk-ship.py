# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-nav-walk-ship.py ───
#!/usr/bin/env python3
"""cloud-android-nav-walk-ship -- #2449: was a cancelled Ship run superseded by a newer push?

  cloud-android-nav-walk-ship.py RUN_ID < runs.json   (GET actions/workflows/<ship>/runs?branch=main)
  cloud-android-nav-walk-ship.py --selftest

Prints the head_sha of the newest run of the same workflow created after RUN_ID, for another commit, that has not itself failed or been
cancelled, and exits 0. Exits 1 otherwise: the run was cancelled for some other reason and the walk stays red.
"""
import json, sys


def superseding(runs, run_id):
    mine = next((r for r in runs if r["id"] == run_id), None)
    if mine is None or mine.get("conclusion") != "cancelled":
        return None
    newer = [r for r in runs if r["created_at"] > mine["created_at"] and r["head_sha"] != mine["head_sha"]
             and r.get("conclusion") in (None, "success")]
    return max(newer, key=lambda r: r["created_at"])["head_sha"] if newer else None


def selftest():
    def run(i, sha, conclusion):
        return {"id": i, "head_sha": sha, "conclusion": conclusion, "created_at": "2026-01-01T00:00:%02dZ" % i}
    cut = run(1, "a", "cancelled")
    cases = [("a newer run of another commit supersedes", [run(2, "b", "success"), cut], "b"),
             ("a newer run still in progress supersedes", [run(2, "b", None), cut], "b"),
             ("mutant: cancelled with no newer run stays red", [cut, run(0, "z", "success")], None),
             ("mutant: a re-dispatch of the same commit does not excuse it", [run(2, "a", "success"), cut], None),
             ("mutant: a newer run that failed does not excuse it", [run(2, "b", "failure"), cut], None),
             ("mutant: a failed Ship is never superseded", [run(2, "b", "success"), run(1, "a", "failure")], None)]
    bad = 0
    for name, runs, want in cases:
        ok = superseding(runs, 1) == want
        bad += not ok
        print("  %s %s" % ("PASS" if ok else "FAIL", name))
    return 1 if bad else 0


if __name__ == "__main__":
    if sys.argv[1:] == ["--selftest"]:
        sys.exit(selftest())
    sha = superseding(json.load(sys.stdin)["workflow_runs"], int(sys.argv[1]))
    if not sha:
        sys.exit(1)
    print(sha)
