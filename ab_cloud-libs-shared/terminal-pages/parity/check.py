#!/usr/bin/env python3
"""#2490 field parity of the shared settings pages with the preference screens they replaced.

parity/xml is the frozen copy of the XML both terminals had (byte-equal in both). Every preference of it (screen, category, kind, key,
title, summaries, default value, hidden flag, sub-screen) must be in SettingsModel.kt, and nothing else; every string resource it names
must exist in the app; every value key must be answered by the page's PreferenceDataStore of that app.

usage: check.py <app-dir>      exit 1 on a difference
"""
import os, re, sys
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
MODEL = os.path.join(HERE, "../src/commonMain/kotlin/com/diegonmarcos/fleet/terminalpages/SettingsModel.kt")
APP = "{http://schemas.android.com/apk/res-auto}"
# screen_of: the fragment class a preference opened -> the screen that fragment inflated


def screen_of(fragment):
    tail = fragment.rsplit("fragments.settings.", 1)[1]
    parts = tail.replace("PreferencesFragment", "").split(".")
    snake = lambda s: re.sub(r"(?<=[a-z])(?=[A-Z])|(?<=API)|(?<=IO)(?=[A-Z])", "_", s).strip("_").lower()
    if len(parts) == 1:   # TermuxAPIPreferencesFragment -> termux_api_preferences
        name = parts[0].replace("Termux", "", 1)
        return "termux_preferences" if not name else "termux_%s_preferences" % name.lower()
    group, leaf = parts
    leaf = {"Debugging": "debugging", "TerminalIO": "terminal_io", "TerminalView": "terminal_view"}[leaf]
    return "termux_%s_preferences" % leaf if group == "termux" else "%s_%s_preferences" % (group, leaf)


def res(v):
    return v.split("/", 1)[1] if v is not None else None


def from_xml(name):
    out = []

    def walk(node, category):
        for c in node:
            tag = c.tag.rsplit(".", 1)[-1]
            if tag == "PreferenceCategory":
                walk(c, res(c.get(APP + "title")))
                continue
            fragment = c.get(APP + "fragment")
            kind = {"Preference": "LINK" if fragment else "ACTION", "SwitchPreferenceCompat": "TOGGLE", "ListPreference": "CHOICE"}[tag]
            out.append((kind, c.get(APP + "key"), res(c.get(APP + "title")), res(c.get(APP + "summary")),
                        res(c.get(APP + "summaryOn")), res(c.get(APP + "summaryOff")), screen_of(fragment) if fragment else None,
                        c.get(APP + "defaultValue"), c.get(APP + "isPreferenceVisible") == "false", category))

    walk(ET.parse(os.path.join(HERE, "xml", name + ".xml")).getroot(), None)
    return out


def model():
    """Run SettingsModel.kt's declarations: the DSL is a list of calls with string literals, read as Python."""
    text = open(MODEL).read()
    text = re.sub(r"//[^\n]*|/\*.*?\*/", "", text, flags=re.S)
    body = text[text.index("private fun link("):]
    pages = {}

    def item(kind, key, title, summary=None, on=None, off=None, target=None, default=None, hidden=False, category=None):
        return dict(kind=kind, key=key, title=title, summary=summary, on=on, off=off, target=target, default=default, hidden=hidden, category=category)

    ns = {
        "link": lambda key, title, summary, target, hidden=False: item("LINK", key, title, summary, target=target, hidden=hidden),
        "action": lambda key, title, summary=None, hidden=False: item("ACTION", key, title, summary, hidden=hidden),
        "toggle": lambda category, key, title, on, off, default: item("TOGGLE", key, title, on=on, off=off, category=category, default=default),
        "logLevel": lambda: item("CHOICE", "log_level", "termux_log_level_title", default="1", category="termux_logging_header"),
    }
    ns["debuggingLink"] = lambda t: ns["link"](t, "termux_debugging_preferences_title", "termux_debugging_preferences_summary", t)
    ns["keyLogging"] = lambda: ns["toggle"]("termux_logging_header", "terminal_view_key_logging_enabled",
                                            "termux_terminal_view_key_logging_enabled_title", "termux_terminal_view_key_logging_enabled_on",
                                            "termux_terminal_view_key_logging_enabled_off", False)

    def page(pid, xml, store=None, items=()):
        pages[pid] = dict(xml=xml, store=store, items=list(items))

    # pages written in the list
    listed = body[body.index("val SETTINGS_PAGES"):]
    listed = listed[listed.index("listOf("):]
    end = listed.index("\n) + pluginPages(")
    src = listed[:end + 2].replace("ROOT_PAGE", "'settings'").replace("listOf(", "_list(").replace("SettingsPage(", "page(")
    src = src.replace("true", "True").replace("false", "False")
    ns.update(page=page, _list=lambda *a: list(a), true=True, false=False)
    eval(src.strip(), ns)
    # pluginPages(plugin, debugging): the screen of a Termux plugin app and its debugging screen
    for plugin, args in re.findall(r'pluginPages\("(\w+)", listOf\(((?:\w+\(\)(?:, )?)+)\)\)', listed):
        debug = [ns[n]() for n in re.findall(r"(\w+)\(\)", args)]
        page("termux_%s" % plugin, "termux_%s_preferences" % plugin, items=[ns["debuggingLink"]("termux_%s_debugging" % plugin)])
        page("termux_%s_debugging" % plugin, "termux_%s_debugging_preferences" % plugin, "%s.debugging" % plugin, debug)
    return pages


def main(app):
    bad = []
    pages = model()
    shipped = sorted(f[:-4] for f in os.listdir(os.path.join(HERE, "xml")))
    declared = sorted(p["xml"] for p in pages.values())
    if shipped != declared:
        bad.append("screens differ: XML only %s, model only %s" % (sorted(set(shipped) - set(declared)), sorted(set(declared) - set(shipped))))
    strings = set()
    for module in ("app", "termux-shared"):
        strings |= set(re.findall(r'<string name="(\w+)"', open(os.path.join(app, module, "src/main/res/values/strings.xml")).read()))
    for pid, p in pages.items():
        if p["xml"] not in shipped:
            continue
        want = from_xml(p["xml"])
        have = []
        for i in p["items"]:
            target = pages[i["target"]]["xml"] if i["target"] else None
            have.append((i["kind"], i["key"], i["title"], i["summary"], i["on"], i["off"], target, i["default"], i["hidden"], i["category"]))
        if len(want) != len(have):
            bad.append("%s: %d preferences in XML, %d in the model" % (p["xml"], len(want), len(have)))
        for w, h in zip(want, have):
            w, h = list(w), list(h)
            if w[1] is None:       # the XML gave the sub-screen rows no key
                w[1] = h[1]
            if w[0] == "TOGGLE":   # the XML left the switch default to the store (model: TermuxPreferenceConstants)
                h[7] = None
            if w != h:
                bad.append("%s: XML %s != model %s" % (p["xml"], w, h))
            for name in (h[2], h[3], h[4], h[5], h[9]):
                if name and name not in strings:
                    bad.append("%s: string %s is not in %s's res/values" % (p["xml"], name, app))
        values = [i for i in p["items"] if i["kind"] in ("TOGGLE", "CHOICE")]
        if not values:
            continue
        group, cls = "termux", {"debugging": "Debugging", "terminal_io": "TerminalIO", "terminal_view": "TerminalView"}.get(p["store"])
        if cls is None:
            group, cls = "termux_" + p["store"].split(".")[0], "Debugging"
        java = os.path.join(app, "app/src/main/java/com/termux/app/fragments/settings", group, cls + "PreferencesDataStore.java")
        code = open(java).read() if os.path.isfile(java) else ""
        for i in values:
            if 'case "%s":' % i["key"] not in code:
                bad.append("%s: %s does not handle %s" % (p["xml"], os.path.relpath(java, app), i["key"]))
    for b in bad:
        print("FAIL " + b)
    if not bad:
        print("ok  %d screens, %d preferences: the shared pages carry every field of the former XML" % (
            len(pages), sum(len(p["items"]) for p in pages.values())))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(os.path.abspath(sys.argv[1])))
