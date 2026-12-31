#!/bin/sh
# #2319 Camera: one top menu, the option icon row, the zoom presets. Static half (CameraOptionsTest is the behaviour half):
#   T1 FIELD PARITY: every view id and string of the two former menus (settings.xml and the More settings screen, as
#      they stood before #2319) is on the shared control list (shared CameraViewState.kt::PANEL_CONTROLS, which #2490
#      put in place of the never-shown panel's layouts), every listed string is still declared and every listed action
#      is in res/xml/camera_options.xml. Only the second screen's own chrome is gone (app bar, scroll view, root) and
#      the button that opened it, whose label is now the section title.
#   T2 there is no second config screen: MoreSettings is not an activity, not in the manifest, nothing starts it.
#   T3 the icon row and the zoom presets are drawn from res/xml/camera_options.xml, above and below the preview.
#   T4 every category and option of camera-settings-reference.md is declared, each with a control or an honest reason.
# Every check is then run against planted defects; a defect that leaves every check green fails this tester.
set -eu
APP_DIR="$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)"
export APP_DIR

python3 - <<'PY'
import os, re, sys
import xml.etree.ElementTree as ET

APP = os.environ["APP_DIR"]
M = "app/src/main/"
J = M + "java/cld/camera/"
FILES = {
    "list": "shared/src/commonMain/kotlin/cld/camera/shared/CameraViewState.kt",
    "strings": M + "res/values/strings.xml",
    "layout": M + "res/layout/activity_main.xml",
    "manifest": M + "AndroidManifest.xml",
    "dialog": J + "ui/ViewSettings.kt",
    "panel": J + "ui/activities/MoreSettings.kt",
    "main": J + "ui/activities/MainActivity.kt",
    "cam": J + "CamConfig.kt",
    "options": J + "ui/CameraOptions.kt",
    "xml": M + "res/xml/camera_options.xml",
    "chrome": "shared/src/commonMain/kotlin/cld/camera/shared/ViewfinderChrome.kt",
    "catalog": J + "ui/CameraOptionsCatalog.kt",
    "md": "camera-settings-reference.md",
}
IDS = """location_toggle aspect_ratio_toggle torch_toggle_option flash_toggle_option grid_toggle_option settings_scrollview
self_illumination_setting self_illumination_switch video_quality_setting video_quality_spinner include_audio_setting
include_audio_switch enable_eis_setting enable_eis_switch wait_for_focus_lock_setting wait_for_focus_lock_switch
voice_shutter_setting voice_shutter_desc voice_shutter_switch focus_timeout_spinner timer_setting timer_spinner identify_live
general_settings gyroscope_setting gyroscope_setting_icon gyroscope_setting_title gyroscope_setting_description
gyroscope_setting_switch camera_sounds_setting camera_sounds_icon camera_sounds_title camera_sounds_description
camera_sounds_switch photo_settings zsl_setting zsl_icon zsl_setting_title zsl_setting_subtitle zsl_setting_toggle
save_image_as_preview_setting save_image_as_preview_icon save_image_as_preview_title save_image_as_preview_subtitle
save_image_as_preview_toggle photo_quality_setting photo_quality_icon photo_quality_title photo_quality_subtitle photo_quality
image_route_setting image_route_subtitle sound_route_setting sound_route_subtitle highest_res_setting highest_res_icon
highest_res_setting_title highest_res_setting_subtitle highest_res_setting_toggle remove_exif_setting remove_exif_icon
remove_exif_title remove_exif_subtitle remove_exif_toggle video_settings save_video_as_preview_setting
save_video_as_preview_icon save_video_as_preview_title save_video_as_preview_subtitle save_video_as_preview_toggle
storage_location_settings storage_location_setting storage_location_icon storage_location_title storage_location_field
refresh_storage_location""".split()
STRINGS = """aspect_ratio aspect_ratio_16_9 aspect_ratio_4_3 enable_eis flash_off focus_timeout geo_tagging grid_off identify_title
include_audio more_settings self_illumination timer torch video_quality voice_shutter voice_shutter_desc wait_for_focus_lock
camera_sounds camera_sounds_desc general gyroscope_setting_desc gyroscope_suggestions highest_res_setting
highest_res_setting_desc image_quality image_quality_desc image_route_title percent_symbol photo remove_exif_subtitle
remove_exif_title revert_back_to_dcim save_as_image_preview_desc save_as_video_preview_desc save_image_as_previewed
save_video_as_previewed sound_route_title storage storage_location video_setting_title zsl_setting_desc zsl_setting_title""".split()


def code(t):
    t = re.sub(r"<!--.*?-->|/\*.*?\*/", "", t, flags=re.S)
    return "\n".join(l for l in t.split("\n") if not re.match(r"\s*//", l))


def panel_entries(t):
    """(field, actions, ids, strings) of every PanelControl(...) on the shared list."""
    out = []
    for body in re.findall(r"PanelControl\(((?:\s*\"[^\"]*\",?)+)\s*\)", code(t)):
        args = re.findall(r'"([^"]*)"', body)
        out.append(tuple(args + [""] * (4 - len(args))))
    return out


def checks(s):
    bad = []
    def need(label, ok):
        if not ok:
            bad.append(label)
    entries = panel_entries(s["list"])
    ids = {i for e in entries for i in e[2].split()}
    need("T1 ids lost: %s" % sorted(set(IDS) - ids), set(IDS) <= ids)
    used = {t for e in entries for t in e[3].split()}
    need("T1 strings lost: %s" % sorted(set(STRINGS) - used), set(STRINGS) <= used)
    declared_strings = set(re.findall(r'<string name="(\w+)"', s["strings"]))
    need("T1 strings undeclared: %s" % sorted(used - declared_strings), used <= declared_strings)
    declared_actions = set(re.findall(r'<option [^>]*action="(\w+)"', s["xml"]))
    listed = {a for e in entries for a in e[1].split()}
    need("T1 listed actions not in the strip: %s" % sorted(listed - declared_actions), bool(listed) and listed <= declared_actions)
    need("T1 the strip refreshes the values on open", "more.refresh()" in code(s["dialog"]) and "settings.sync()" in code(s["options"]))
    need("T1 the fleet Configs entries are kept", all(
        "FleetConfigsEntries.open(activity, FleetConfigsPage.%s)" % p in code(s["options"]) for p in ("General", "About")))
    need("T2 no second config activity", "MoreSettings" not in code(s["manifest"]))
    need("T2 nothing starts one", "MoreSettings.start" not in code(s["dialog"]) + code(s["cam"]) + code(s["main"]))
    need("T2 the button to it is gone", "more_settings" not in re.findall(r'android:id="@\+id/(\w+)"', code(s["layout"])))
    lay, main = code(s["layout"]), code(s["main"])
    need("T3 the preview sits one row down", 'android:layout_below="@id/camera_options_scroll"' in lay)
    bar = code(s["chrome"]).split("fun OptionBar(")[-1].split("object ZoomPresets")[0]
    need("T3 the icon row scrolls", "horizontalScroll(rememberScrollState())" in bar
         and re.search(r'ComposeView\s+android:id="@\+id/camera_options_scroll"', lay) is not None)
    need("T3 the zoom presets sit below the box, centred",
         re.search(r'zoom_presets"[^>]*android:layout_above="@id/three_buttons"[^>]*android:layout_centerHorizontal="true"', lay) is not None)
    need("T3 the camera box ends above the presets", re.search(r'main_frame"[^>]*android:layout_marginBottom="152dp"', lay) is not None)
    need("T3 the row is built from the declaration", "buildCameraOptionsRow(binding.cameraOptionsScroll, catalog, chromeRotation)" in main
         and "catalog.categories.map { OptionIcon(it.id, it.title, it.short) }" in code(s["catalog"]) and "items.forEachIndexed" in bar)
    need("T3 the presets are built from the declaration", "ZoomPresetRow(binding.zoomPresets, catalog.zoomPresets, chromeRotation)" in main)
    need("T3 both rows turn with the phone", "chromeRotation.degrees = iconRotation" in main and code(s["chrome"]).count(".rotate(angle)") == 2)
    need("T3 a preset sets the zoom ratio", "cameraControl?.setZoomRatio(ratio)" in main)
    need("T3 the highlight follows the camera", "mActivity.zoomPresets.update(it.zoomRatio" in code(s["cam"]))
    need("T3 the zoom bar stays", '@+id/zoom_bar"' in lay)
    root = ET.fromstring(s["xml"].encode())
    cats = [dict(c.attrib, options=[o.attrib for o in c.findall("option")]) for c in root.findall("category")]
    titles = [t.strip() for t in re.findall(r"^## \d+\. (.*)", s["md"], re.M)]
    need("T4 fifteen categories in the reference's order", len(titles) == 15 and [c["title"] for c in cats] == titles)
    bullets = [b.replace("`", "").rstrip(":").strip() for b in re.findall(r"^\* \*\*(.+?)\*\*", s["md"], re.M)]
    names = {o["name"] for c in cats for o in c["options"]}
    need("T4 options lost: %s" % [b for b in bullets if b not in names], all(b in names for b in bullets))
    need("T4 one of action/builtin/reason each",
         all(sum(1 for k in ("action", "builtin", "reason") if o.get(k)) == 1 for c in cats for o in c["options"]))
    actions = {o["action"] for c in cats for o in c["options"] if o.get("action")}
    wired = set(re.findall(r'"(\w+)" to (?:Control|modeControl|flashControl|idleControl)\b', code(s["options"])))
    need("T4 every declared action has a control: %s" % sorted(actions ^ wired), actions == wired)
    need("T4 zoom presets are 0.5 1 2 4 6", [float(z.get("preset")) for z in root.findall("zoom")] == [0.5, 1, 2, 4, 6])
    return bad


src = {k: open(os.path.join(APP, p), encoding="utf-8").read() for k, p in FILES.items()}
bad = checks(src)
for f in bad:
    print("  FAIL  " + f)
print("  %d failure(s)" % len(bad))

MUTATIONS = [
    ("a row of the second menu is dropped", "list", "remove_exif_subtitle remove_exif_toggle\"", "remove_exif_subtitle gone\""),
    ("a row of the first menu is dropped", "list", "timer_setting timer_spinner", "timer_setting gone"),
    ("a label is dropped", "list", '"wait_for_focus_lock"),', '""),'),
    ("a label is undeclared", "strings", '<string name="geo_tagging"', '<string name="geo_tag_gone"'),
    ("a listed action leaves the strip", "xml", 'action="storage_reset"', 'action="gone"'),
    ("the values are not refreshed", "options", "settings.sync()", "settings.hashCode()"),
    ("a Configs entry is not opened", "options", "FleetConfigsPage.About)", "FleetConfigsPage.General)"),
    ("the second screen is back", "manifest", "</application>", '<activity android:name=".ui.activities.MoreSettings"/></application>'),
    ("the preview is not moved down", "layout", 'android:layout_below="@id/camera_options_scroll"', ""),
    ("the box runs under the presets", "layout", 'android:layout_marginBottom="152dp"', 'android:layout_marginBottom="0dp"'),
    ("the row is hardcoded", "main", "buildCameraOptionsRow(binding.cameraOptionsScroll, catalog, chromeRotation)", "drawRow()"),
    ("the row stops scrolling", "chrome", "horizontalScroll(rememberScrollState())", "padding()"),
    ("the categories are not the declared ones", "catalog", "catalog.categories.map { OptionIcon(it.id, it.title, it.short) }", "emptyList()"),
    ("the rows stop turning", "main", "chromeRotation.degrees = iconRotation", ""),
    ("a preset does nothing", "main", "cameraControl?.setZoomRatio(ratio)", "cameraControl?.toString()"),
    ("pinch is not mirrored", "cam", "mActivity.zoomPresets.update(it.zoomRatio", "noop(it.zoomRatio"),
    ("an option is dropped", "xml", '<option name="Flash Off" action="flash_off" />', ""),
    ("an action has no control", "options", '"flip" to Control', '"flop" to Control'),
    ("an option is neither wired nor explained", "xml", 'reason="No burst capture"', 'x="y"'),
    ("a preset changes", "xml", 'preset="6"', 'preset="8"'),
]
mut = 0
for name, key, old, new in MUTATIONS:
    if old not in src[key]:
        print("  STALE MUT " + name); mut += 1; continue
    m = dict(src); m[key] = src[key].replace(old, new)
    if checks(m):
        print("  PASS  MUT " + name)
    else:
        print("  FAIL  MUT %s — survived every check" % name); mut += 1
print("── T1-T4 + mutations: %d failure(s) ──" % (len(bad) + mut))
sys.exit(1 if bad or mut else 0)
PY
