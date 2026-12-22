#!/usr/bin/env python3
"""#2217 A3: generate Specialists' WhatlangData.kt from the whatlang crate (MIT, the version the C3 ML Routing gateway locks).

The gateway's nlp/lang-detect is whatlang::detect; Cloud SI's on-device copy must give the same answer, so its tables are
not re-typed: this reads the crate's own sources (scripts/chars.rs, scripts/lang_mapping.rs, alphabets/latin.rs,
alphabets/cyrillic.rs, trigrams/profiles.rs) and writes them as Kotlin data. Usage:
  gen-whatlang-kt.py WHATLANG_SRC_DIR OUT.kt
WHATLANG_SRC_DIR is the crate's src/ (cargo fetch puts it under ~/.cargo/registry/src/*/whatlang-<version>/src).
"""
import re, sys, os

src, out = sys.argv[1], sys.argv[2]
version = os.path.basename(os.path.dirname(os.path.abspath(src)))
read = lambda p: open(os.path.join(src, p), encoding="utf-8").read()

def rust_char(tok):
    tok = tok.strip()
    assert tok[0] == "'" and tok[-1] == "'", tok
    body = tok[1:-1]
    m = re.fullmatch(r"\\u\{([0-9A-Fa-f]+)\}", body)
    if m: return int(m.group(1), 16)
    if body == "\\\\": return ord("\\")
    if body == "\\'": return ord("'")
    if body == "\\n": return 10
    if body == "\\t": return 9
    assert len(body) == 1, tok
    return ord(body)

def kt_str(s):
    o = []
    for ch in s:
        c = ord(ch)
        if ch in '"\\$': o.append("\\" + ch)
        elif 0x20 <= c < 0x7f: o.append(ch)
        elif c <= 0xFFFF: o.append("\\u%04x" % c)
        else:
            c -= 0x10000
            o.append("\\u%04x\\u%04x" % (0xD800 + (c >> 10), 0xDC00 + (c & 0x3FF)))
    return '"' + "".join(o) + '"'

# 1. the script classifiers, in raw_detect_script's order (scripts/detect.rs).
chars = read("scripts/chars.rs").split("#[cfg(test)]")[0]
funcs = {}
for m in re.finditer(r"fn is_(\w+)\(ch: char\) -> bool \{\s*matches!\(ch,(.*?)\)\s*\}", chars, re.S):
    ranges = []
    for alt in m.group(2).split("|"):
        alt = re.sub(r"//[^\n]*", "", alt).strip().rstrip(",").strip()
        if not alt: continue
        if "..=" in alt:
            a, b = alt.split("..=")
            ranges.append((rust_char(a), rust_char(b)))
        else:
            c = rust_char(alt); ranges.append((c, c))
    funcs[m.group(1)] = ranges
detect = read("scripts/detect.rs")
order = re.findall(r"\(Script::(\w+), chars::is_(\w+), 0\)", detect)
assert len(order) == 25, order
for _, f in order: assert f in funcs, f

# 2. script -> langs (scripts/lang_mapping.rs).
lm = read("scripts/lang_mapping.rs")
consts = {m.group(1): re.findall(r"Lang::(\w+)", m.group(2)) for m in re.finditer(r"const (\w+_LANGS): \[Lang; \d+\] = \[(.*?)\];", lm, re.S)}
script_langs = {}
body = lm[lm.index("pub fn script_langs"):]
for m in re.finditer(r"Script::(\w+)(?:\s*\|\s*Script::(\w+))? => &(\w+_LANGS|\[[^\]]*\])", body):
    langs = consts[m.group(3)] if m.group(3) in consts else re.findall(r"Lang::(\w+)", m.group(3))
    script_langs[m.group(1)] = langs
    if m.group(2): script_langs[m.group(2)] = langs
assert len(script_langs) == 25, sorted(script_langs)

# 3. the alphabets (alphabets/latin.rs, alphabets/cyrillic.rs).
def alphabets(p, table):
    t = read(p).split("#[cfg(test)]")[0]
    cs = {m.group(1): m.group(2) for m in re.finditer(r'const (\w+): &str =\s*"([^"]*)";', t)}
    tb = t[t.index(table):]
    tb = tb[:tb.index("];")]
    return [(l, cs[c]) for l, c in re.findall(r"\(Lang::(\w+), (\w+)\)", tb)]
latin = alphabets("alphabets/latin.rs", "LATIN_ALPHABETS")
cyr = alphabets("alphabets/cyrillic.rs", "CYRILLIC_ALPHABETS")
assert len(latin) == 36 and len(cyr) == 6, (len(latin), len(cyr))

# 4. the trigram profiles (trigrams/profiles.rs), in file order per script list.
prof = read("trigrams/profiles.rs")
groups = {}
for m in re.finditer(r"pub static (\w+)_LANGS: LangProfileList = &\[(.*?)\n\];", prof, re.S):
    langs = []
    for lm_ in re.finditer(r"\(\s*Lang::(\w+),\s*&\[(.*?)\],\s*\)", m.group(2), re.S):
        tris = re.findall(r"Trigram\(('(?:\\.|\\u\{[0-9A-Fa-f]+\}|[^'])'), ('(?:\\.|\\u\{[0-9A-Fa-f]+\}|[^'])'), ('(?:\\.|\\u\{[0-9A-Fa-f]+\}|[^'])')\)", lm_.group(2))
        s = "".join(chr(rust_char(a)) + chr(rust_char(b)) + chr(rust_char(c)) for a, b, c in tris)
        langs.append((lm_.group(1), s, len(tris)))
    groups[m.group(1)] = langs
assert sorted(groups) == ["ARABIC", "CYRILLIC", "DEVANAGARI", "HEBREW", "LATIN"], sorted(groups)

# 5. codes (lang.rs: Lang::Eng => "eng").
codes = dict(re.findall(r'Lang::(\w+) => "([a-z]{3})"', read("lang.rs")))

MIT = """
whatlang is distributed under the MIT License:

Copyright (c) Serhii Potapov and the whatlang contributors

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
documentation files (the "Software"), to deal in the Software without restriction, including without limitation the
rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit
persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the
Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE
WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR
OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
"""
L = []
w = L.append
w("// GENERATED by ac_cloud-superintel/tools/gen-whatlang-kt.py from the whatlang crate (%s, https://github.com/greyblake/whatlang-rs):" % version)
w("// the tables of the C3 ML Routing gateway's nlp/lang-detect, so the on-device answer is the same. Do not edit.")
w("//")
for line in MIT.strip().split("\n"): w(("// " + line).rstrip())
w("package com.diegonmarcos.cloudsuperintel.specialists")
w("")
w("internal object WhatlangData {")
w("    const val SOURCE = %s" % kt_str(version))
w("    /** raw_detect_script's classifier order: script name and its inclusive code point ranges (flattened lo, hi pairs). */")
w("    val SCRIPTS: List<Pair<String, IntArray>> = listOf(")
for sname, f in order:
    flat = ", ".join("0x%X, 0x%X" % r for r in funcs[f])
    w("        %s to intArrayOf(%s)," % (kt_str(sname), flat))
w("    )")
w("    /** Script name to its languages (ISO 639-3), in whatlang's order. */")
w("    val SCRIPT_LANGS: Map<String, List<String>> = mapOf(")
for s in [s for s, _ in order]:
    w("        %s to listOf(%s)," % (kt_str(s), ", ".join(kt_str(codes[l]) for l in script_langs[s])))
w("    )")
for name, al in (("LATIN_ALPHABETS", latin), ("CYRILLIC_ALPHABETS", cyr)):
    w("    val %s: List<Pair<String, String>> = listOf(" % name)
    for l, a in al: w("        %s to %s," % (kt_str(codes[l]), kt_str(a)))
    w("    )")
w("    /** Per multi-language script: language and its profile, 300 trigrams of 3 code points each, most frequent first. */")
w("    val PROFILES: Map<String, List<Pair<String, String>>> = mapOf(")
for g in ["LATIN", "CYRILLIC", "ARABIC", "DEVANAGARI", "HEBREW"]:
    w("        %s to listOf(" % kt_str(g.capitalize()))
    for l, s, n in groups[g]:
        w("            %s to %s," % (kt_str(codes[l]), kt_str(s)))
    w("        ),")
w("    )")
w("    /** Trigram counts per profile, so a reader can check every profile string parses to exactly this many. */")
w("    val PROFILE_SIZES: Map<String, Int> = mapOf(%s)" % ", ".join("%s to %d" % (kt_str(codes[l]), n) for g in groups.values() for l, _, n in g))
w("}")
open(out, "w", encoding="utf-8").write("\n".join(L) + "\n")
print("wrote", out, sum(len(g) for g in groups.values()), "profiles")
