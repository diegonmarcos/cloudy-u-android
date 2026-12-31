#!/bin/sh
# #2433 Camera: the tools strip holds every option; no top-left settings chevron, no mode-chips row. Static half:
#   P1 FIELD PARITY: every control of the former settings panel (and the fleet Configs buttons it added in code) is on
#      the shared control list (shared CameraViewState.kt::PANEL_CONTROLS) with the strip action(s) that have its effect,
#      each declared in res/xml/camera_options.xml and wired in ui/CameraOptions.kt. A control with no row here fails,
#      and so does a value of CameraViewState that no control of the list names.
#   P2 the Modes tool shows ModeNav's page strip (the former chips): every build.json::ui photo page, from any mode.
#   P3 the chevron and the chips row are not drawn, and nothing opens the former panel.
# Every check is then run against planted defects; a defect that leaves every check green fails this tester.
set -eu
APP_DIR="$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)"
export APP_DIR

python3 - <<'PY'
import glob, json, os, re, sys
import xml.etree.ElementTree as ET

APP = os.environ["APP_DIR"]
M = "app/src/main/"
A = "{http://schemas.android.com/apk/res/android}"
CONTROLS = {
    "location_toggle": "geotag", "aspect_ratio_toggle": "aspect", "torch_toggle_option": "torch",
    "flash_toggle_option": "flash_off flash_on flash_auto", "grid_toggle_option": "grid",
    "self_illumination_switch": "self_illum", "video_quality_spinner": "video_quality", "include_audio_switch": "audio",
    "enable_eis_switch": "eis", "wait_for_focus_lock_switch": "wait_focus", "voice_shutter_switch": "voice_shutter",
    "focus_timeout_spinner": "focus_timeout", "timer_spinner": "timer", "identify_live": "identify",
    "gyroscope_setting": "level", "gyroscope_setting_switch": "level",
    "camera_sounds_setting": "sounds", "camera_sounds_switch": "sounds",
    "zsl_setting": "zsl", "zsl_setting_toggle": "zsl",
    "save_image_as_preview_setting": "save_image_preview", "save_image_as_preview_toggle": "save_image_preview",
    "photo_quality_setting": "photo_quality", "photo_quality": "photo_quality",
    "image_route_setting": "image_route", "sound_route_setting": "sound_route",
    "highest_res_setting": "highest_res", "highest_res_setting_toggle": "highest_res",
    "remove_exif_setting": "strip_exif", "remove_exif_toggle": "strip_exif",
    "save_video_as_preview_setting": "save_video_preview", "save_video_as_preview_toggle": "save_video_preview",
    "storage_location_setting": "storage", "storage_location_field": "storage", "refresh_storage_location": "storage_reset",
}
IN_CODE = ["configs_general", "configs_about"]
# held by CameraViewState beside a control's own value
NOT_A_CONTROL = {"videoQualities", "selfIlluminationWasOn", "voiceShutterDescription"}


def code(t):
    t = re.sub(r"<!--.*?-->|/\*.*?\*/", "", t, flags=re.S)
    return "\n".join(l for l in t.split("\n") if not re.match(r"\s*//", l))


def checks(s):
    bad = []
    def need(label, ok):
        if not ok:
            bad.append(label)
    listed = {}
    for body in re.findall(r"PanelControl\(((?:\s*\"[^\"]*\",?)+)\s*\)", code(s["list"])):
        field, actions, ids = re.findall(r'"([^"]*)"', body)[:3]
        for vid in ids.split():
            listed[vid] = (field, actions)
    found = set(listed) & set(CONTROLS)
    need("P1 panel controls that vanished: %s" % sorted(set(CONTROLS) - found), set(CONTROLS) <= found)
    for vid in sorted(found):
        need("P1 %s keeps its strip action(s)" % vid, listed[vid][1] == CONTROLS[vid])
    values = {v for v in re.findall(r"^    var (\w+)", code(s["list"]), re.M)
              if not v.endswith(("Shown", "Enabled")) and v not in NOT_A_CONTROL}
    named = {f for f, _ in listed.values() if f}
    need("P1 values with no listed control: %s" % sorted(values ^ named), bool(values) and values == named)
    root = ET.fromstring(s["xml"].encode())
    declared = {o.get("action") for o in root.iter("option")}
    options = code(s["options"])
    wired = set(re.findall(r'"(\w+)" to (?:Control|modeControl|flashControl|idleControl)\b', options))
    for action in sorted(set(" ".join(CONTROLS.values()).split()) | set(IN_CODE)):
        need("P1 %s is declared in the strip" % action, action in declared)
        need("P1 %s is wired" % action, action in wired)
    need("P1 the Configs entries open the fleet pages", "FleetConfigsPage.General)" in options and "FleetConfigsPage.About)" in options)
    need("P1 the panel is synced before a tool is read", "settings.sync()" in options)
    pages = [p["id"] for sec in json.loads(s["build"])["ui"]["sections"] if sec["id"] == "photo" for p in sec["pages"]]
    need("P2 the six photo pages are declared", pages == ["auto", "face_retouch", "portrait", "night", "hdr", "camera"])
    modes = [c for c in root.findall("category") if c.get("id") == "modes"]
    need("P2 the Modes tool declares the photo pages", len(modes) == 1 and modes[0].get("pages") == "photo")
    need("P2 the Modes tool shows the strip", "if (category.pages != null) content.addView(modePicker(activity, activity.modeStrip)" in options
         and "builder.setView(content)" in options)
    need("P2 the tools draw the shared option list", "content.addView(" in options and "optionListView(builder.context, rows," in options)
    for label, token in (("copies every page", "pages = strip.pages"), ("highlights the current one", "selectedId = strip.selectedId"),
                         ("picks as the strip did", "strip.onSelect(it)")):
        need("P2 the picker %s" % label, token in options)
    need("P2 the strip holds every page from any mode", "val pages = allSections.firstOrNull { it.pages.isNotEmpty() }?.pages.orEmpty()" in code(s["modenav"]))
    need("P2 ModeNav gets the strip the tool reads", "modeStrip = PageTabsView(this)" in s["all"] and "binding.cameraModeIsland, modeStrip," in s["all"])
    layout = code(s["layout"])
    need("P3 no settings chevron", "settings_option" not in layout and "settings_icon" not in layout)
    need("P3 no mode-chips row", "PageTabsView" not in layout)
    need("P3 nothing opens the former panel", "SettingsDialog" not in s["all"] and "settingsDialog" not in s["all"]
         and not any(os.path.exists(os.path.join(APP, M, "res/layout", n)) for n in ("settings.xml", "more_settings.xml")))
    return bad


def read(rel):
    return open(os.path.join(APP, rel), encoding="utf-8").read()


src = {
    "list": read("shared/src/commonMain/kotlin/cld/camera/shared/CameraViewState.kt"),
    "layout": read(M + "res/layout/activity_main.xml"), "xml": read(M + "res/xml/camera_options.xml"),
    "options": read(M + "java/cld/camera/ui/CameraOptions.kt"), "modenav": read(M + "java/cld/camera/ui/ModeNav.kt"),
    "build": read("build.json"),
    "all": "\n".join(code(open(p, encoding="utf-8").read()) for p in glob.glob(os.path.join(APP, M, "java/cld/**/*.kt"), recursive=True)),
}
bad = checks(src)
for f in bad:
    print("  FAIL  " + f)
print("  %d failure(s)" % len(bad))

MUTATIONS = [
    ("an option only the removed panel has", "list", "    var geoTagging = false", "    var newSwitch = false\n    var geoTagging = false"),
    ("a control is dropped from the list", "list", '"location_toggle"', '"location_gone"'),
    ("a control names another action", "list", '"torch", "torch", "torch_toggle_option"', '"torch", "flip", "torch_toggle_option"'),
    ("a strip option is dropped", "xml", '<option name="Voice Shutter" action="voice_shutter" />', ""),
    ("an action loses its control", "options", '"sound_route" to idleControl', '"sound_rout" to idleControl'),
    ("a Configs entry is dropped", "xml", '<option name="Configs: About" action="configs_about" />', ""),
    ("the chevron is drawn again", "layout", "</RelativeLayout>", '<ImageButton android:id="@+id/settings_option" /></RelativeLayout>'),
    ("the chips row is drawn again", "layout", "</RelativeLayout>", "<com.diegonmarcos.superapp.bottomnav.PageTabsView /></RelativeLayout>"),
    ("a mode is missing from Modes", "build", '"id": "face_retouch"', '"id": "face_gone"'),
    ("Modes loses the pages", "xml", 'pages="photo"', ""),
    ("the tool does not show the strip", "options", "content.addView(modePicker(", "content.hashCode(modePicker("),
    ("the strip is never put in the dialog", "options", "builder.setView(content)", "builder"),
    ("the tools draw their own list", "options", "optionListView(builder.context, rows,", "ownList(rows,"),
    ("pages vanish outside the photo family", "modenav", "allSections.firstOrNull { it.pages.isNotEmpty() }?.pages", "section?.pages"),
    ("the picker picks nothing", "options", "strip.onSelect(it)", "Unit"),
    ("the panel is opened again", "all", "settings.sync()", "activity.settingsDialog.show()"),
    ("the values are not synced", "options", "settings.sync()", "settings.hashCode()"),
]
mut = 0
for name, key, old, new in MUTATIONS:
    if old not in src[key]:
        print("  STALE MUT " + name); mut += 1; continue
    m = dict(src); m[key] = src[key].replace(old, new, 1)
    if checks(m):
        print("  PASS  MUT " + name)
    else:
        print("  FAIL  MUT %s — survived every check" % name); mut += 1
print("── P1-P3 + mutations: %d failure(s) ──" % (len(bad) + mut))
sys.exit(1 if bad or mut else 0)
PY
