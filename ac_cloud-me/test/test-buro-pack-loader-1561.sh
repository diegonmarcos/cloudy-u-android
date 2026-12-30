#!/usr/bin/env bash
# #1561 the Buro pack loader is wired, pins a real ed25519 PUBLIC key, and holds no GitHub App or secret.
# Static; no build, no network. The behaviour (verify, cache, sealing, access states) is BuroPackLoader1561Test.
set -u
cd "$(dirname "$0")/.."
FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }
echo "[ac_cloud-me] buro-pack-loader-1561"
python3 - <<'PY' && ok "build.json buro.pack_verify_key is an ed25519 SPKI public key" || bad "build.json buro.pack_verify_key is not an ed25519 SPKI public key"
import base64, json
k = base64.b64decode(json.load(open("build.json"))["buro"]["pack_verify_key"])
assert len(k) == 44 and k.startswith(bytes.fromhex("302a300506032b6570032100")), "not an ed25519 SPKI"
PY
grep -q 'BURO_PACK_VERIFY_KEY' app/build.gradle && ok "gradle exposes BURO_PACK_VERIFY_KEY" || bad "gradle does not expose BURO_PACK_VERIFY_KEY"
grep -q 'BURO_PACK_VERIFY_KEY' app/src/main/java/com/diegonmarcos/cloudme/App.kt && grep -q 'BuroPackLoader' app/src/main/java/com/diegonmarcos/cloudme/App.kt && ok "App installs the live loader" || bad "App does not install the live loader"
if grep -Eqi 'client_id|client_secret|BEGIN [A-Z ]*PRIVATE KEY' app/src/main/java/com/diegonmarcos/cloudme/BuroPackLoader.kt build.json; then bad "a GitHub App client id or private key is present"; else ok "no GitHub App client id, no private key"; fi
grep -q 'Ed25519Check.verify' app/src/main/java/com/diegonmarcos/cloudme/BuroPackLoader.kt && ok "every pack is verified before it is opened" || bad "the loader does not verify"
grep -q 'BuroDeviceKey.install()' app/src/main/java/com/diegonmarcos/cloudme/App.kt && grep -q 'PURPOSE_AGREE_KEY' app/src/main/java/com/diegonmarcos/cloudme/BuroDeviceKey.kt && ok "the phone makes its X25519 key in the Keystore and publishes the public half" || bad "no device key is made or published"
[ "$FAILS" -eq 0 ] && echo "RESULT: PASS" || { echo "RESULT: FAIL ($FAILS)"; exit 1; }
