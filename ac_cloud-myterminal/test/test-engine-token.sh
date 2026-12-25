#!/usr/bin/env bash
# #2363 the my-konsole engine token on the phone (EngineToken.java on a JVM, transport.js under node), with mutants:
#   T1  the write script files the token mode 600 and only a CI-shaped value is accepted
#   T2  the probe against a stand-in engine: refused without a token, accepted with the right one; an open engine reads UNSAFE
#   T3  only a fingerprint is shown; a missing token is 'token not delivered', never silence
#   T4  transport.js sends the token as the FIRST frame, or says it was not delivered
set -euo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
exec python3 - "$APP" <<'PY'
import base64, hashlib, os, socket, struct, subprocess, sys, tempfile, threading

app = sys.argv[1]
src = open(os.path.join(app, "hub/src/main/java/com/diegonmarcos/ide/EngineToken.java"), encoding="utf-8").read()
js_path = os.path.join(app, "hub/src/main/assets/frontend/js/transport.js")
js = open(js_path, encoding="utf-8").read()
work = tempfile.mkdtemp(prefix="engine-token-")
fails = 0
TOKEN = hashlib.sha256(b"fixture").hexdigest()

def ok(c, m):
    global fails
    print(("  ok   " if c else "  FAIL ") + m)
    fails += (not c)

def engine(open_to_all):
    """A stand-in for my-konsole-engine: first data frame must be the auth op (unless open_to_all)."""
    s = socket.socket(); s.bind(("127.0.0.1", 0)); s.listen(8)
    def frame(f):
        h = f.read(2); n = h[1] & 127
        if n == 126: n = struct.unpack(">H", f.read(2))[0]
        mask = f.read(4); p = f.read(n)
        return bytes(b ^ mask[i % 4] for i, b in enumerate(p)).decode()
    def serve(c):
        try:
            f = c.makefile("rb")
            while f.readline() not in (b"\r\n", b""): pass
            c.sendall(b"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n")
            first = frame(f)
            authed = first == '{"op":"auth","token":"%s"}' % TOKEN
            if authed: first = frame(f)
            reply = '{"ev":"fs_result","rid":1,"ok":false}' if (authed or open_to_all) else '{"ev":"error","error":"unauthorized"}'
            c.sendall(bytes([0x81, len(reply)]) + reply.encode())
        except Exception:
            pass
        finally:
            c.close()
    def loop():
        while True:
            c, _ = s.accept(); threading.Thread(target=serve, args=(c,), daemon=True).start()
    threading.Thread(target=loop, daemon=True).start()
    return s.getsockname()[1]

strict, lax = engine(False), engine(True)
spare = socket.socket(); spare.bind(("127.0.0.1", 0)); dead = spare.getsockname()[1]; spare.close()

HARNESS = r'''
import com.diegonmarcos.ide.EngineToken;
import com.diegonmarcos.ide.EngineToken.Gate;
public class T {
  static int fails = 0;
  static void t(boolean c, String m) { if (!c) { fails++; System.out.println("  FAIL " + m); } }
  public static void main(String[] a) {
    if (a[0].equals("script")) { System.out.print(EngineToken.writeScript(a[1])); return; }
    String tok = a[1];
    int strict = Integer.parseInt(a[2]), lax = Integer.parseInt(a[3]), dead = Integer.parseInt(a[4]);
    t(EngineToken.probe("127.0.0.1", strict, null, 3000) == Gate.REFUSED, "no token is refused");
    t(EngineToken.probe("127.0.0.1", strict, tok, 3000) == Gate.ACCEPTED, "the delivered token is accepted");
    t(EngineToken.probe("127.0.0.1", strict, tok.replace(tok.charAt(0), 'z'), 3000) == Gate.REFUSED, "another token is refused");
    t(EngineToken.probe("127.0.0.1", lax, null, 3000) == Gate.ACCEPTED, "an open engine is seen as open");
    t(EngineToken.probe("127.0.0.1", dead, null, 3000) == Gate.NOT_LISTENING, "nothing listening");
    t(EngineToken.verdict(Gate.ACCEPTED, Gate.ACCEPTED).startsWith("UNSAFE"), "open engine reads UNSAFE");
    t(EngineToken.verdict(Gate.REFUSED, Gate.ACCEPTED).equals("engine answers only with the token"), "sound engine");
    t(EngineToken.verdict(Gate.REFUSED, null).contains(EngineToken.NOT_DELIVERED), "missing token is named");
    t(EngineToken.verdict(Gate.REFUSED, Gate.REFUSED).contains("refuses this phone's token"), "stale engine token");
    t(EngineToken.verdict(Gate.NOT_LISTENING, null).contains("not running"), "stopped engine");
    String f = EngineToken.fingerprint(tok);
    t(f.matches("sha256:[0-9a-f]{12}") && !tok.startsWith(f.substring(7)), "a fingerprint, not the value");
    for (String bad : new String[]{null, "", "short", tok + "'; id; '", tok + "\n"}) {
      t(!EngineToken.valid(bad), "refused as a token: " + (bad == null ? "null" : bad.length() + " chars"));
      try { EngineToken.writeScript(bad); t(false, "script built for a bad value"); }
      catch (IllegalArgumentException e) { t(e.getMessage().startsWith(EngineToken.NOT_DELIVERED), "refusal says not delivered"); }
    }
    System.exit(fails == 0 ? 0 : 1);
  }
}
'''

def build(java):
    d = tempfile.mkdtemp(dir=work)
    os.makedirs(os.path.join(d, "com/diegonmarcos/ide"))
    a = os.path.join(d, "com/diegonmarcos/ide/EngineToken.java"); open(a, "w", encoding="utf-8").write(java)
    h = os.path.join(d, "T.java"); open(h, "w").write(HARNESS)
    out = os.path.join(d, "out"); os.makedirs(out)
    c = subprocess.run(["javac", "-encoding", "utf-8", "-d", out, a, h], capture_output=True, text=True)
    return (out, "") if c.returncode == 0 else (None, c.stderr)

def verdict(java):
    """Problems found in this EngineToken.java; [] when sound."""
    out, err = build(java)
    if out is None: return ["COMPILE: " + err]
    run = lambda *x: subprocess.run(["java", "-cp", out, "T"] + list(x), capture_output=True, text=True, timeout=120)
    r = run("check", TOKEN, str(strict), str(lax), str(dead))
    problems = [] if r.returncode == 0 else [r.stdout.strip() or r.stderr.strip()[-300:]]
    home = tempfile.mkdtemp(dir=work)
    script = run("script", TOKEN).stdout
    s = subprocess.run(["sh", "-s"], input=script, text=True, capture_output=True, env={"HOME": home, "PATH": os.environ["PATH"]})
    f = os.path.join(home, ".config/my-konsole/engine.token")
    if s.returncode != 0 or not os.path.isfile(f) or open(f).read() != TOKEN + "\n":
        problems.append("the script did not file the token")
    elif os.stat(f).st_mode & 0o777 != 0o600:
        problems.append("engine.token is mode %o, not 600" % (os.stat(f).st_mode & 0o777))
    return problems

sound = verdict(src)
ok(sound == [], "T1-T3 EngineToken behaviour " + str(sound))
for name, a, b in [
    ("world-readable token file", 'chmod 600 \\"$d/engine.token.new\\"', 'chmod 644 \\"$d/engine.token.new\\"'),
    ("any string accepted as a token", '[0-9a-fA-F]{32,128}', '(?s).+'),
    ("the probe sends no auth frame", 'if (token != null) send(', 'if (false) send('),
    ("an open engine reported as sound", 'if (without == Gate.ACCEPTED) return', 'if (without == null) return'),
    ("the value shown instead of a fingerprint", 'return b.toString();', 'return "sha256:" + token;'),
]:
    assert src.count(a) == 1, "mutant no longer applies: " + name
    ok(verdict(src.replace(a, b)) != [], "mutant killed: " + name)

NODE = r'''
const [path, mode] = process.argv.slice(1);
const sent = [], on = {}, shown = [];
global.WebSocket = class { addEventListener(e, f) { (on[e] = on[e] || []).push(f); } send(f) { sent.push(JSON.parse(f)); } };
global.window = { AndroidTerm: { engineToken: () => (mode === "token" ? "feedface" : "") } };
require(path);
window.Transport.onPty("t", (s) => shown.push(s));
window.Transport.ptyStart("t", 80, 24, "");
on.open.forEach((f) => f());
if (mode !== "token") on.message.forEach((f) => f({ data: '{"ev":"error","error":"unauthorized"}' }));
console.log(JSON.stringify({ first: sent[0] || null, shown: shown.join("") }));
'''
def transport(text, mode):
    import json
    p = os.path.join(tempfile.mkdtemp(dir=work), "transport.js"); open(p, "w", encoding="utf-8").write(text)
    r = subprocess.run(["node", "-e", NODE, p, mode], capture_output=True, text=True)
    return json.loads(r.stdout) if r.returncode == 0 else {"first": None, "shown": r.stderr}

def js_problems(text):
    p = []
    if transport(text, "token")["first"] != {"op": "auth", "token": "feedface"}: p.append("the token is not the first frame")
    if "token not delivered" not in transport(text, "none")["shown"]: p.append("a missing token is not named")
    return p

got = js_problems(js)
ok(got == [], "T4 transport.js " + str(got))
for name, a, b in [
    ("no auth frame", 'if (token) ws.send(', 'if (false) ws.send('),
    ("silent without a token", 'if (!token && window.AndroidTerm) connErr', 'if (false) connErr'),
]:
    assert js.count(a) == 1, "mutant no longer applies: " + name
    ok(js_problems(js.replace(a, b)) != [], "mutant killed: " + name)

sys.exit(1 if fails else 0)
PY
