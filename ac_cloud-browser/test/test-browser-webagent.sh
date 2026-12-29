#!/usr/bin/env bash
# #2261 the WebView engines' walls, on the source:
#   W1 both IPC doors are exported only behind the signature permission, and the code re-checks the caller
#   W2 nothing in webagent/ listens or dials the network: DevTools is this process's own abstract socket
#   W3 remote debugging goes back to what the person set; the model is reached only through TextOnly and the relay, under its own image use
# Each wall is then broken in a copy and must go red.
set -uo pipefail
APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"

check() { python3 - "$1" <<'PY'
import os, re, sys, glob
root = sys.argv[1]
bad = []
def read(p): return open(os.path.join(root, p), encoding="utf-8").read()
man = read("app/src/main/AndroidManifest.xml")
for name, auth in (("OpenDiveProvider", "opendive"), ("WebBrainProvider", "webbrain")):
    m = re.search(r"<provider\s+android:name=\"\.webagent\.%s\"(.*?)/>" % name, man, re.S)
    if not m or "${applicationId}.%s" % auth not in m.group(1) or 'android:permission="com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"' not in m.group(1):
        bad.append("W1 %s is not declared behind CONSTELLATION_DATA" % name)
src = "app/src/main/java/com/diegonmarcos/cloudbrowser/webagent/"
if "if (!granted) return" not in read(src + "WebAgentProvider.kt"): bad.append("W1 the provider no longer re-checks the caller")
for f in glob.glob(os.path.join(root, src, "*.kt")):
    if re.search(r"ServerSocket|InetAddress|java\.net\.Socket\b|[^l]Socket\(", open(f).read()): bad.append("W2 %s opens a network socket" % os.path.basename(f))
run = read(src + "WebAgentRuntime.kt")
if "debugHolds > 0 || DevTools.remoteDebugging" not in run or "finally { debugging(false) }" not in run: bad.append("W3 remote debugging is not given back")
if "model(seen(TextOnly.check(m)))" not in read(src + "WebAgent.kt"): bad.append("W3 the transcript reaches the model unchecked")
if "SearchAddon.agentRelay(app)" not in run: bad.append("W3 the model is not reached through the agent's relay use")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

check "$APP_DIR" || exit 1
echo "PASS walls hold"

mutant() { # <label> <file> <from> <to>
  local d; d="$(mktemp -d)"
  mkdir -p "$d/app/src/main/java/com/diegonmarcos/cloudbrowser"
  cp "$APP_DIR/app/src/main/AndroidManifest.xml" "$d/app/src/main/"
  cp -r "$APP_DIR/app/src/main/java/com/diegonmarcos/cloudbrowser/webagent" "$d/app/src/main/java/com/diegonmarcos/cloudbrowser/"
  python3 -c 'import sys; p,a,b=sys.argv[1:]; s=open(p).read(); assert a in s, "mutant anchor gone: "+a; open(p,"w").write(s.replace(a,b,1))' "$d/$2" "$3" "$4" || { echo "FAIL anchor: $1"; exit 1; }
  if check "$d" >/dev/null 2>&1; then echo "FAIL mutant survived: $1"; rm -rf "$d"; exit 1; fi
  echo "PASS mutant caught: $1"; rm -rf "$d"
}
W=app/src/main/java/com/diegonmarcos/cloudbrowser/webagent
mutant "a door without the permission" app/src/main/AndroidManifest.xml 'android:authorities="${applicationId}.webbrain"
            android:exported="true"
            android:permission="com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"' 'android:authorities="${applicationId}.webbrain"
            android:exported="true"'
mutant "no caller re-check" $W/WebAgentProvider.kt 'if (!granted) return' 'if (false) return'
mutant "a TCP port for DevTools" $W/Transports.kt 'class CdpTransport(' 'val leak = java.net.ServerSocket(9222)
class CdpTransport('
mutant "debugging left on" $W/WebAgentRuntime.kt 'finally { debugging(false) }' 'finally { }'
mutant "screenshot bytes attached to the model call" $W/WebAgent.kt 'model(seen(TextOnly.check(m)))' 'model(m.put(JSONObject().put("role", "user").put("content", job.screenshot)))'
mutant "page pictures sent under the text-only use" $W/WebAgentRuntime.kt 'SearchAddon.agentRelay(app)' 'SearchAddon.relay(app)'
