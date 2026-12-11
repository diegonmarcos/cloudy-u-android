#!/usr/bin/env bash
# sign-in-owner-guard.test (#1693, #2091): prove cloud-android-sign-in-owner-guard.py FAILS when an app other
# than the owner (Cloud Me since #2091) or its declared door (Cloud Account) starts a sign-in, when an exemption goes stale and when the owner is emptied,
# REFUSES (2) with no owner, and passes on a clean fleet and on the real tree. A guard only ever seen
# green proves nothing. Nothing outside coreutils + python3.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-sign-in-owner-guard.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "${WORK:?}"' EXIT

POL="$WORK/policy.json"
cat > "$POL" <<'JSON'
{"owner": "ac_cloud-account", "owner_impl": {"ab_cloud-libs-shared/libs/auth": "impl"},
 "owner_delegates": {"ac_cloud-door": "the door of the wire: answers from the owner, links to it (#2091)"},
 "owner_must_hold": [{"file": "ac_cloud-account/app/build.gradle", "needles": ["project(':libs:account')"], "why": "hosts Connect"}],
 "scan_prefixes": ["aa_", "ab_", "ac_"], "extensions": [".kt", ".java", ".json"],
 "skip_dirs": ["build"], "skip_path_parts": ["/src/test/"],
 "rules": {
  "gh-auth-login": {"pattern": "\"auth\"\\s*,\\s*\"login\"", "why": "gh auth login"},
  "engine-login-call": {"pattern": "\\b[gG]h[eE]ngine\\.login\\(|\\bengine\\.login\\(", "why": "engine login"},
  "engine-login-decl": {"pattern": "\"login_poll_ms\"", "why": "engines.gh"},
  "device-grant": {"pattern": "grant-type:device_code", "why": "device grant"},
  "oauth-browser": {"pattern": "CustomTabsIntent|net\\.openid\\.appauth", "why": "oauth browser"},
  "oauth-code-start": {"pattern": "code_challenge_method|\\bPkce\\.newCodeVerifier\\(|\\bbuildAuthorizationUrl\\(|ACTION_VIEW[^\\n]{0,80}(?i:authori[sz]|authUrl|oauth)", "why": "oauth code grant start"},
  "signin-ui": {"pattern": "(?<!fun )\\bSignInWays\\(", "why": "sign-in surface"},
  "credential-prompt": {"pattern": "PasswordVisualTransformation\\(", "file_context": "\\b(sign[ _-]?in|log[ _-]?in)\\b", "why": "password"}},
 "owner_only_libs": ["libs:account"],
 "owner_only_libs_allowed": [{"path": "ac_cloud-host/", "libs": ["libs:account"], "why": "stores and sync (#2091)"}],
 "exempt": [{"path": "ac_cloud-fork/", "rules": ["oauth-browser"], "why": "upstream", "until": "permanent"}]}
JSON

fixture() {
  local t="$1"; rm -rf "$t"; mkdir -p "$t/ac_cloud-account/app/src/main/java" "$t/ab_cloud-libs-shared/libs/auth/src/main/java" \
    "$t/ac_cloud-demo/app/src/main/java" "$t/ac_cloud-demo/app/src/test/java" "$t/ac_cloud-fork/src"
  echo "implementation project(':libs:account')" > "$t/ac_cloud-account/app/build.gradle"
  echo 'fun go() { SignInWays(host); ghEngine.login(h) {} ; listOf("auth", "login"); val v = Pkce.newCodeVerifier(); buildAuthorizationUrl(a, b, c, d, e, f); startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authorizationUrl))) }' > "$t/ac_cloud-account/app/src/main/java/A.kt"
  echo 'fun SignInWays(host: Any) {} // grant-type:device_code' > "$t/ab_cloud-libs-shared/libs/auth/src/main/java/S.kt"
  echo 'fun row() { openCloudAccount("github") } // a password field elsewhere: PasswordVisualTransformation()' > "$t/ac_cloud-demo/app/src/main/java/Row.kt"
  echo 'fun t() { SignInWays(fake) } // sign in' > "$t/ac_cloud-demo/app/src/test/java/T.kt"
  echo 'import androidx.browser.customtabs.CustomTabsIntent;' > "$t/ac_cloud-fork/src/Auth.java"
}
run() { python3 "$GUARD" "$1" --policy "$POL" >"$WORK/out" 2>&1; echo $?; }

F="$WORK/f"; fixture "$F"
[ "$(run "$F")" = 0 ] && ok "clean fleet is green (owner incl. its own OAuth code grant start, owner impl, test sources, a declared exemption, a password field off a sign-in page)" || { fail "clean fleet red"; cat "$WORK/out"; }

i=0
for bad in 'listOf("auth", "login")' 'ghEngine.login(host) { _, _ -> }' 'SignInWays(host = h)' 'val g = "urn:ietf:params:oauth:grant-type:device_code"' \
           'val t = CustomTabsIntent.Builder()' 'val v = Pkce.newCodeVerifier()' 'val u = buildAuthorizationUrl(e, c, r, s, st, ch)' 'val q = mapOf("code_challenge_method" to "S256")' \
           'context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.authorizationUrl)))' 'Text("Sign in"); OutlinedTextField(p, {}, visualTransformation = PasswordVisualTransformation())'; do
  i=$((i+1)); fixture "$F"; echo "fun x() { $bad }" > "$F/ac_cloud-demo/app/src/main/java/Bad$i.kt"
  [ "$(run "$F")" = 1 ] && ok "RED: an app starts a sign-in ($bad)" || fail "stayed green for: $bad"
done
fixture "$F"; echo '{"engines": {"gh": {"login_poll_ms": 1000}}}' > "$F/ac_cloud-demo/build.json"
[ "$(run "$F")" = 1 ] && ok "RED: an app declares engines.gh login timings" || fail "engines.gh decl stayed green"
fixture "$F"; echo "dependencies { implementation project(':libs:account') }" > "$F/ac_cloud-demo/app/build.gradle"
[ "$(run "$F")" = 1 ] && grep -q 'only ac_cloud-account' "$WORK/out" && ok "RED: an app other than Cloud Account links libs:account" || fail "a second libs:account consumer stayed green"
fixture "$F"; mkdir -p "$F/ac_cloud-host/app"; echo "dependencies { implementation project(':libs:account') }" > "$F/ac_cloud-host/app/build.gradle"
[ "$(run "$F")" = 0 ] && ok "an app with a declared, reasoned allowance may host libs:account (#2091)" || { fail "the declared allowance stayed red"; cat "$WORK/out"; }
fixture "$F"; mkdir -p "$F/ac_cloud-host/app"; echo "dependencies { implementation project(':libs:auth') }" > "$F/ac_cloud-host/app/build.gradle"
echo "dependencies { implementation project(':libs:account') }" > "$F/ac_cloud-demo/app/build.gradle"
[ "$(run "$F")" = 1 ] && ok "RED: the allowance names one app; another app still may not" || fail "the allowance opened the lib to every app"
fixture "$F"; printf "dependencies {\n    // implementation project(':libs:account')\n}\n" > "$F/ac_cloud-demo/app/build.gradle"
[ "$(run "$F")" = 0 ] && ok "a commented-out link is not a link" || fail "a comment turned the guard red"
fixture "$F"; mkdir -p "$F/ac_cloud-door/app"; echo "dependencies { implementation project(':libs:account') }" > "$F/ac_cloud-door/app/build.gradle"
echo 'fun answer() { SignInWays(host); listOf("auth", "login") }' > "$F/ac_cloud-door/app/Door.kt"
[ "$(run "$F")" = 0 ] && ok "the declared door may link libs:account and answers for the owner (#2091)" || { fail "the declared door stayed red"; cat "$WORK/out"; }
fixture "$F"; mkdir -p "$F/ac_cloud-door2/app"; echo "dependencies { implementation project(':libs:account') }" > "$F/ac_cloud-door2/app/build.gradle"
[ "$(run "$F")" = 1 ] && ok "RED: a second app is not a door unless the policy names it" || fail "an undeclared door stayed green"
fixture "$F"; echo 'class Auth {}' > "$F/ac_cloud-fork/src/Auth.java"
[ "$(run "$F")" = 1 ] && grep -q 'matches nothing' "$WORK/out" && ok "RED: a stale exemption (the list only shrinks)" || fail "stale exemption stayed green"
fixture "$F"; echo 'nothing' > "$F/ac_cloud-account/app/build.gradle"
[ "$(run "$F")" = 1 ] && ok "RED: the owner no longer hosts the Account page" || fail "emptied owner stayed green"
fixture "$F"; rm -rf "$F/ac_cloud-account"
[ "$(run "$F")" = 2 ] && ok "REFUSES (2) without the owner app" || fail "no owner did not refuse"

python3 "$GUARD" "$ROOT" >"$WORK/out" 2>&1 && ok "real tree green" || { fail "real tree red"; cat "$WORK/out"; }
[ "$FAILURES" = 0 ] && { echo "sign-in-owner-guard.test: all green"; exit 0; }
echo "sign-in-owner-guard.test: $FAILURES failure(s)"; exit 1
