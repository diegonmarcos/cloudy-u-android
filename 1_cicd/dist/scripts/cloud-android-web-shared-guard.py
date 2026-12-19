# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-web-shared-guard.py ───
#!/usr/bin/env python3
"""cloud-android-web-shared-guard -- #2203: the Kotlin files the wasm page shares with the Android app stay wasm-pure and closed.

An app with data/web_shared.json lists the files of its Android sources that its wasm page compiles as they are
(the web build copies exactly those into its source set). Rules:
  H1  every listed file exists, and `count` equals the list length (the list only grows; a removal lowers nothing)
  H2  no listed file names Android, java.*, javax.*, org.json, R.<resource>, BuildConfig, Context, Locale, System, String.format
      (comments and string literals are not code)
  H3  a listed file names no top-level declaration that lives in an unlisted file of the same source tree
      (it would not compile in the wasm set)
  H4  a file of the same tree that is not listed is not named by web/build.gradle.kts (the copy task reads the list only)
USAGE  cloud-android-web-shared-guard.py [ROOT]     EXIT 0 pass - 1 fail
"""
import glob, json, os, re, sys

COMMENT = re.compile(r"//[^\n]*|/\*.*?\*/", re.S)
STRING = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"')
BAD = re.compile(
    r"^import (android\.|androidx\.(?!compose)|java\.|javax\.|org\.json|dalvik|com\.diegonmarcos\.cloudc3\.R$|"
    r"com\.diegonmarcos\.(?!cloudc3\.)(?!superapp\.(?:uikit|bottomnav)))"
    r"|\bBuildConfig\b|\bR\.(?:string|drawable|id|color|raw|plurals|array)\b|\bContext\b|\bLog\.|\bSystem\.|\.format\(|\bLocale\b|@Volatile|@JvmStatic|@JvmField|@JvmOverloads|@Throws", re.M)
TDECL = re.compile(r"^(?:(?:internal|public|data|sealed|enum|abstract|open|inline|value|annotation)\s+)*(?:class|object|interface|typealias)\s+(\w+)", re.M)
FDECL = re.compile(r"^(?:(?:internal|public|inline)\s+)*(?:fun|val|var)\s+(?:<[^>]*>\s*)?(?:[\w.<>?]+\.)?(\w+)", re.M)


def code(t):
    blank = lambda m: re.sub(r"[^\n]", " ", m.group(0))
    return STRING.sub(lambda m: '""', COMMENT.sub(blank, t))


def main(root):
    bad, n = [], 0
    for sj in sorted(glob.glob(os.path.join(root, "*", "data", "web_shared.json"))):
        d = json.load(open(sj)); app = os.path.dirname(os.path.dirname(sj)); an = os.path.basename(app)
        base = os.path.join(app, d["root"]); n += 1
        listed = d["files"]
        if d.get("count") != len(listed):
            bad.append("H1 %s: count %s != %d listed files (the list only grows)" % (an, d.get("count"), len(listed)))
        src = {}
        for dp, _, fs in os.walk(base):
            for f in fs:
                if f.endswith(".kt"):
                    p = os.path.join(dp, f); src[os.path.relpath(p, base)] = code(open(p).read())
        owner = {}
        for rel, c in src.items():
            for rx in (TDECL, FDECL):
                for m in rx.finditer(c):
                    owner.setdefault(m.group(1), set()).add(rel)
        # what the wasm page declares itself (one per target, same package and signature as the Android file) is provided
        provided = set()
        for kt in glob.glob(os.path.join(app, "web", "src", "**", "*.kt"), recursive=True):
            c = code(open(kt).read())
            for rx in (TDECL, FDECL):
                provided |= {m.group(1) for m in rx.finditer(c)}
        for rel in listed:
            if rel not in src:
                bad.append("H1 %s: %s is not a file of the Android sources" % (an, rel)); continue
            for m in BAD.finditer(src[rel]):
                if m.group(0) == "@Volatile" and "import kotlin.concurrent.Volatile" in open(os.path.join(base, rel)).read():
                    continue
                bad.append("H2 %s/%s: not wasm-pure: %s" % (an, rel, m.group(0).strip()[:50])); break
            for w in sorted(set(re.findall(r"\b[A-Za-z_]\w*\b", src[rel]))):
                o = owner.get(w)
                if o and rel not in o and not (o & set(listed)) and w not in provided:
                    bad.append("H3 %s/%s: names %s, declared only in unlisted %s" % (an, rel, w, sorted(o)[0])); break
        g = os.path.join(app, "web", "build.gradle.kts")
        if os.path.isfile(g):
            t = open(g).read()
            for rel in src:
                if rel not in listed and re.search(r'["/]' + re.escape(rel) + r'"', t):
                    bad.append("H4 %s: web/build.gradle.kts names unlisted %s" % (an, rel))
    for b in bad:
        print("FAIL " + b)
    print("web shared: %d app(s) checked, %d failure(s)" % (n, len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else ".")))
