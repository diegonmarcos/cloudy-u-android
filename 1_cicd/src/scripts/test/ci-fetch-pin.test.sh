#!/usr/bin/env bash
# #2450 the pin check stays behind the retried fetch: a wrong sha256 fails at once (one download, nothing written).
set -eu
cd "$(dirname "$0")/../../../.."
python3 - <<'PY'
import json, os, sys, tempfile, importlib.util
spec = importlib.util.spec_from_file_location("f", "ac_cloud-code/tools/fetch-native-tools.py")
f = importlib.util.module_from_spec(spec); spec.loader.exec_module(f)
assert f.get.__module__ == "cloud_ci_fetch", "fetch-native-tools does not download through cloud_ci_fetch"
calls = []
f.get = lambda url: calls.append(url) or b"not the pinned bytes"
with tempfile.TemporaryDirectory() as out:
    assert f.main("ac_cloud-code", out) == 1, "a sha256 mismatch passed"
    assert len(calls) == 1, "a sha256 mismatch was downloaded again"
    assert not any(n for _, _, fs in os.walk(out) for n in fs), "mismatching bytes were written"
print("PASS a sha256 mismatch fails at once")
PY
