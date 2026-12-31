#!/usr/bin/env bash
# #2490 libs:chat became Kotlin Multiplatform: every public declaration the Android-only lib had still exists for Android.
# test/fixtures/chat-public-api.txt is the list read from the Android-only sources (one "Owner kind name(parameter types)" per line); the
# declarations of today's src/commonMain + src/main must contain every line. Plants a removed function and requires RED.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
LIB="$HERE/../../ab_cloud-libs-shared/libs/chat"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }
api() {   # api <libs/chat copy>: the public declarations of the Android build
python3 - "$1" <<'PY'
import os, re, sys
OPEN, CLOSE = "([{<", ")]}>"
def split(s):
    out, depth, cur = [], 0, ""
    for i, ch in enumerate(s):
        if ch in OPEN: depth += 1
        elif ch in CLOSE and not (ch == ">" and s[i - 1:i] == "-"): depth -= 1
        if ch == "," and depth == 0: out.append(cur); cur = ""
        else: cur += ch
    return out + [cur]
def paren(s, i):
    depth = 0
    for j in range(i, len(s)):
        depth += {"(": 1, ")": -1}.get(s[j], 0)
        if depth == 0: return j
    return len(s) - 1
def ptype(p):
    p = p.split(":", 1)[1] if ":" in p else p
    depth = 0
    for i, ch in enumerate(p):
        if ch == "(": depth += 1
        elif ch == ")": depth -= 1
        elif ch == "=" and depth == 0: p = p[:i]; break
    return re.sub(r"\s", "", p).replace("ChatContext", "Context").replace("ChatIOException", "IOException")
DECL = re.compile(r"(?P<mods>(?:\b(?:public|private|internal|protected|actual|expect|override|open|abstract|sealed|data|const|operator|suspend|inline|fun(?= interface))\s+)*)"
                  r"\b(?P<kind>class|interface|object|fun|val|var)\b(?:\s+<[^>]*>)?\s*(?P<name>(?:[\w?<>]+\.)?\w*)")
def declarations(src):
    src = re.sub(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\])\'', '""', src)
    src = re.sub(r"//[^\n]*|/\*.*?\*/", " ", src, flags=re.S)
    stack, pending, i, n = [], None, 0, len(src)   # stack: the owner of each open brace (None = a body whose declarations are local)
    while i < n:
        if src[i] == "{": stack.append(pending); pending = None; i += 1; continue
        if src[i] == "}": stack and stack.pop(); i += 1; continue
        if src[i] == "(": i = paren(src, i) + 1; continue
        m = DECL.match(src, i) if (i == 0 or not (src[i - 1].isalnum() or src[i - 1] == "_")) else None
        if not m: i += 1; continue
        kind, name, mods, j = m["kind"], m["name"], m["mods"].split(), m.end()
        if kind == "object" and not name: name = "Companion"
        visible = None not in stack and not {"private", "internal"} & set(mods)
        owner = ".".join(x for x in stack if x) or "-"
        k = j
        while k < n and src[k] in " \n\t": k += 1
        if src[k:k + 1] == "<": k = src.index(">", k) + 1
        ctor = re.match(r"\s*(?:actual\s+constructor)?\s*\(", src[k:]) if kind in ("class", "fun") else None
        args, after = [], j
        if ctor:
            start = k + ctor.end() - 1; end = paren(src, start); after = end + 1
            args = [a for a in split(src[start + 1:end]) if a.strip()]
        if visible:
            sig = "(%s)" % ",".join(ptype(a) for a in args) if (kind == "fun" or args) else ""
            print(owner, "class" if kind in ("class", "interface", "object") else kind, name + sig)
            for a in args if kind == "class" else []:
                p = re.match(r"\s*(?:@\w+\s+)*(?:override\s+)?(?:public\s+)?(val|var)\s+(\w+)", a)
                if p: print((owner + "." if owner != "-" else "") + name, p[1], p[2])
        if kind in ("class", "interface", "object"): pending = name if visible else None
        elif kind == "fun": pending = None
        i = after
for root in ("src/commonMain", "src/main"):
    for d, _, files in os.walk(os.path.join(sys.argv[1], root)):
        for f in sorted(files):
            if f.endswith(".kt"): declarations(open(os.path.join(d, f), encoding="utf-8").read())
PY
}
missing() { comm -23 <(sort -u "$HERE/fixtures/chat-public-api.txt") <(api "$1" | sort -u); }
FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }
echo "[superintel-chat-api] libs:chat keeps every public declaration it had"
out="$(missing "$LIB")" && [ -z "$out" ] && ok "all $(sort -u "$HERE/fixtures/chat-public-api.txt" | wc -l) declarations exist" || { bad "declarations are gone:"; echo "$out"; }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
cp -r "$LIB/src" "$W/src"
sed -i 's/fun doPostAction(/fun postAction(/' "$W/src/commonMain/kotlin/com/diegonmarcos/superapp/chat/MattermostClient.kt"
grep -q "doPostAction" <<<"$(missing "$W")" && ok "mutant 'a public function is renamed' is red" || bad "mutant 'a public function is renamed' stayed green"
echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
