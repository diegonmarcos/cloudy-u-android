#!/usr/bin/env python3
"""#2490 the page is public: its generated DriveBuild bakes only what build.json::ui already says in public.
  check-web-drivebuild.py <generated DriveBuild.kt>   exit 1 when a private field has a value, a seed is embedded, or a public one names a private host
"""
import base64, json, re, sys

# the fields the page may carry; every other one is read at runtime behind a sign-in (app/build.gradle keeps the same list)
PUBLIC = {"UI_BOTTOM_NAV", "UI_DEFAULT_SECTION", "UI_GIT_SHEET_JSON", "UI_ICON_DEFAULT", "UI_SECTIONS_B64", "UI_TOP_BAR_B64", "UI_VOLUMES_B64"}
PRIVATE_TEXT = re.compile(r"\b10\.\d+\.\d+\.\d+\b|\b192\.168\.\d+\.\d+\b|[\w.-]+\.diegonmarcos\.com|\b(?:oci|gcp)-(?:apps|mail|proxy)\b|BEGIN [A-Z ]*PRIVATE KEY|[\w.+-]+@[\w-]+\.(?:com|org|net)\b")
FIELD = re.compile(r'^    actual val (\w+): String = "((?:\\.|[^"\\])*)"$', re.M)


def problems(text):
    out = []
    fields = FIELD.findall(text)
    if not fields or len(fields) != len(re.findall(r"^    actual val \w+: String", text, re.M)):
        return ["the generated fields could not all be read"]
    for name, raw in fields:
        value = json.loads('"%s"' % raw.replace("\\$", "$").replace("\\'", "'"))
        if name not in PUBLIC:
            if value:
                out.append("%s is private and has a value in the page" % name)
            continue
        if name.endswith("_B64") and value:
            value = base64.b64decode(value).decode("utf-8")
        hit = PRIVATE_TEXT.search(value)
        if hit:
            out.append("%s names something private: %r" % (name, hit.group(0)[:12] + "..."))
    if "private val seeds: Map<String, String> = emptyMap()\n" not in text:
        out.append("served declarations are embedded in the page")
    return out


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    found = problems(open(sys.argv[1], encoding="utf-8").read())
    for p in found:
        print("FAIL " + p)
    print("web DriveBuild: %s" % ("%d problem(s)" % len(found) if found else "public values only"))
    sys.exit(1 if found else 0)
