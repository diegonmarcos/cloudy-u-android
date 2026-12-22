# 1_cicd/src/data/wip: probe patches (#2216)

A lib batch is compiled on both targets before the ONE push that ships it, on main only (no branch). The batch is committed here as a patch
(`git diff -M` of the change, or the same gzip + base64 as `<name>.patch.gz.b64`); no ship and no path-filtered test watches this directory.
Dispatch `wasm-platform-compile.yml` with `patch_path=1_cicd/src/data/wip/<name>`: both jobs apply the patch on top of main in the runner and commit
nothing back. Iterate by updating the patch and dispatching again. The commit that pushes the real batch removes its patch.

`wip-patch-guard.yml` (`1_cicd/src/scripts/cloud-android-wip-patch-guard.py`) fails when a file here was first committed more than 7 days ago, or is
not a probe patch.
