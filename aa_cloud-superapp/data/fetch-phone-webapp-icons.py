#!/usr/bin/env python3
"""Phone > WebApps (#2148): fetch each web app's OWN icon at build-prep time and commit it as an asset.

For every app of data/phone-webapps.json (url, else the official site/brand asset in SITE/DIRECT below): read the site's HTML, take the largest declared icon (apple-touch-icon, then
`<link rel=icon>` with the biggest `sizes`), and fall back to Google's favicon service (which serves the site's own favicon/touch icon as
a PNG, 128 px) when the page declares none or is unreachable. Only PNG/JPEG/WebP/GIF bytes are accepted (Android decodes them without
help). Output: app/src/main/assets/webapp-icons/<pkg>.png and data/phone-webapp-icons.json (per app: file, source URL, licence note).
An app with no icon found gets NO entry: the page uses the installed app icon only, never a shared globe. Standard library only.
Usage: python3 data/fetch-phone-webapp-icons.py   (rerun when phone-webapps.json changes; offline reruns keep committed icons)
"""
import json, os, re, sys, urllib.request, urllib.parse
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "webapp-icons")
UA = "Mozilla/5.0 (Linux; Android 14) CloudSuperApp-icon-fetch/1"
LICENCE = "Trademark/logo of the site's owner, used only to identify the link to that site; not relicensed."
LICENCE_PLAY = "Icon of the app as its publisher shows it on the official Google Play listing; trademark of the publisher, used only to identify the app; not relicensed."
MAGIC = (b"\x89PNG", b"\xff\xd8\xff", b"RIFF", b"GIF8")

def get(url, limit=1_500_000):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    with urllib.request.urlopen(req, timeout=12) as r:
        return r.read(limit), r.geturl()

def candidates(url):
    try:
        html, final = get(url, 400_000)
        html = html.decode("utf-8", "replace")
    except Exception:
        return []
    out = []
    for m in re.finditer(r"<link\b[^>]*>", html, re.I):
        tag = m.group(0)
        rel = re.search(r'rel=["\']([^"\']+)["\']', tag, re.I); href = re.search(r'href=["\']([^"\']+)["\']', tag, re.I)
        if not rel or not href or "icon" not in rel.group(1).lower() or "mask" in rel.group(1).lower(): continue
        sz = re.search(r'sizes=["\'](\d+)x(\d+)', tag, re.I)
        size = int(sz.group(1)) if sz else (180 if "apple" in rel.group(1).lower() else 0)
        out.append((size, urllib.parse.urljoin(final, href.group(1))))
    out.sort(key=lambda x: -x[0])
    return [u for _, u in out if not u.lower().split("?")[0].endswith((".ico", ".svg"))]

def px(b):
    import struct
    return max(struct.unpack(">II", b[16:24])) if b[:4] == b"\x89PNG" else 64   # JPEG/WebP/GIF: assume usable

# #2148 apps with NO web version (url null) still need their real icon: the official site or brand-asset URL the icon is read from. A DIRECT url is
# an official brand-asset image tried first; SITE is the app's / vendor's official site (its declared touch icon, else the favicon service).
G = "https://ssl.gstatic.com/images/branding/product/2x/%s_96dp.png"
DIRECT = {
    "com.google.android.contacts": [G % "contacts_2022"], "com.google.android.apps.docs.editors.docs": [G % "docs_2020q4"],
    "com.google.android.apps.docs.editors.sheets": [G % "sheets_2020q4"], "com.google.android.apps.docs.editors.slides": [G % "slides_2020q4"],
    "com.google.android.apps.tasks": [G % "tasks_2021"], "com.google.android.apps.tachyon": [G % "meet_2020q4"],
    "com.google.android.apps.walletnfcrel": [G % "wallet_2022"], "com.google.android.youtube": [G % "youtube_2024"],
    "com.google.android.inputmethod.latin": [G % "gboard_2020q4"],
}
SITE = {
    "app.organicmaps": "https://organicmaps.app", "com.sec.android.app.camera": "https://www.samsung.com/us/support/answer/ANS00086267/",
    "com.adsk.sketchbook": "https://www.sketchbook.com", "com.imageline.FLM": "https://www.image-line.com/fl-studio-mobile/",
    "com.sec.android.app.popupcalculator": "https://www.samsung.com", "org.thoughtcrime.securesms": "https://signal.org",
    "com.samsung.android.dialer": "https://www.samsung.com", "com.sec.android.app.myfiles": "https://www.samsung.com",
    "com.rarlab.rar": "https://www.rarlab.com", "com.viscouspot.gitsync": "https://github.com/ViscousPot/GitSync",
    "com.github.android": "https://github.com", "com.brave.browser": "https://brave.com", "md.obsidian": "https://obsidian.md",
    "com.rhmsoft.edit": "https://rhmsoft.com", "com.sec.android.app.clockpackage": "https://www.samsung.com",
    "com.beemdevelopment.aegis": "https://getaegis.app", "com.adobe.reader": "https://www.adobe.com/acrobat/mobile/acrobat-reader.html",
    "com.sec.android.app.shealth": "https://www.samsung.com/us/apps/samsung-health/", "com.urbandroid.sleep": "https://sleep.urbandroid.org",
    "com.garmin.android.apps.connectmobile": "https://connect.garmin.com", "com.bereal.ft": "https://bereal.com", "co.hinge.app": "https://hinge.co",
    "mobi.eup.easygerman": "https://todaii.com", "es.gob.interior.policia.midni": "https://www.dnielectronico.es",
    "com.revolut.revolut": "https://www.revolut.com", "de.dhl.paket": "https://www.dhl.de", "com.ebay.kleinanzeigen": "https://www.kleinanzeigen.de",
    "com.wggesucht.android": "https://www.wg-gesucht.de", "com.trafi.whitelabel.bvg": "https://www.bvg.de", "com.thetrainline": "https://www.thetrainline.com",
    "com.ryanair.cheapflights": "https://www.ryanair.com", "com.rome2rio.www.rome2rio": "https://www.rome2rio.com", "com.comuto": "https://www.blablacar.com",
    "com.booking": "https://www.booking.com", "com.codekarussell.rausgegangen": "https://rausgegangen.de", "com.meetup": "https://www.meetup.com",
    "com.spotify.music": "https://www.spotify.com", "com.shazam.android": "https://www.shazam.com", "com.werewolfapps.online": "https://werewolfonline.eu",
    "ai.perplexity.app.android": "https://www.perplexity.ai", "com.foxdebug.acode": "https://acode.app", "com.termux": "https://termux.dev",
    "com.android.settings": "https://www.android.com", "com.samsung.android.oneconnect": "https://www.smartthings.com",
    "com.samsung.android.goodlock": "https://www.samsung.com", "eu.faircode.netguard": "https://www.netguard.me", "com.wireguard.android": "https://www.wireguard.com",
    "moe.shizuku.privileged.api": "https://shizuku.rikka.app", "org.kde.kdeconnect_tp": "https://kdeconnect.kde.org",
    "com.mobidia.android.mdm": "https://www.mobidia.com", "com.ubnt.usurvey": "https://www.ui.com/wifiman/", "com.digibites.accubattery": "https://accubattery.com",
}

# OEM/system apps that have no public brand asset and no store listing: their icon is the installed app's own launcher icon (PackageManager), the
# first source of the page anyway. Declared here and in phone-webapp-icons.json `installed_only`, so the guard knows no letter tile can result.
INSTALLED_ONLY = {"com.samsung.android.dialer": "Samsung system app, no public brand asset or store listing", "com.android.settings": "Android system app, no public brand asset or store listing"}

def play(pkg):
    """The app's own icon on its official store listing (og:image of the listing, the publisher's icon), or None."""
    try:
        html, _ = get("https://play.google.com/store/apps/details?id=%s&hl=en" % pkg, 2_500_000)
        m = re.search(r'og:image" content="(https://play-lh\.googleusercontent\.com/[^"]+?)=s0', html.decode("utf-8", "replace"))
        if m:
            b, _ = get(m.group(1) + "=s256")
            if len(b) > 200 and b.startswith(MAGIC): return b, "play:" + pkg
    except Exception:
        pass
    return None, None

def fetch(app):
    """The first source of at least 64 px; else the largest smaller one. Returns (pkg, bytes, source)."""
    pkg = app["pkg"]
    url = app.get("url") or SITE.get(pkg) or "https://www.android.com"
    for u in DIRECT.get(pkg, []):
        try:
            b, _ = get(u)
            if len(b) > 200 and b.startswith(MAGIC): return pkg, b, u
        except Exception:
            pass
    host = urllib.parse.urlparse(url)
    svc = lambda u, n: "https://t0.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&size=%d&url=%s" % (n, urllib.parse.quote(u, safe=""))
    srcs = candidates(url)[:3] + [svc(url, 256), svc(url, 128), svc("%s://%s/" % (host.scheme, host.netloc), 256)]
    best = (0, None, None)
    for s in srcs:
        try:
            b, _ = get(s)
        except Exception:
            continue
        if len(b) > 200 and b.startswith(MAGIC):
            n = px(b)
            if n >= 64: return pkg, b, s
            if n > best[0]: best = (n, b, s)
    return pkg, best[1], best[2]

def main():
    d = json.load(open(os.path.join(HERE, "phone-webapps.json")))
    apps = [a for g in d["groups"] for a in g["apps"]]
    os.makedirs(OUT, exist_ok=True)
    mf_path = os.path.join(HERE, "phone-webapp-icons.json")
    icons = {}
    old = json.load(open(mf_path)).get("icons", {}) if os.path.exists(mf_path) else {}
    import hashlib, collections
    with ThreadPoolExecutor(8) as ex:
        res = list(ex.map(fetch, apps))
    # the favicon service answers an unknown site with ONE generic globe: an image shared by several apps is that globe, not an icon
    seen = collections.Counter(hashlib.md5(b).hexdigest() for _, b, _ in res if b)
    for pkg, b, src in res:
        if b and seen[hashlib.md5(b).hexdigest()] > 1: b = None
        if not b: b, src = play(pkg)
        if not b and pkg in old and os.path.exists(os.path.join(OUT, pkg + ".png")):   # offline / failed rerun keeps the committed icon
            icons[pkg] = old[pkg]; continue
        f = os.path.join(OUT, pkg + ".png")
        if b: open(f, "wb").write(b); icons[pkg] = {"file": pkg + ".png", "source": ("https://play.google.com/store/apps/details?id=" + pkg) if str(src).startswith("play:") else src, "licence": LICENCE_PLAY if str(src).startswith("play:") else LICENCE}
        else:
            if os.path.exists(f): os.remove(f)
            print("NO ICON:", pkg, file=sys.stderr)
    json.dump({"_doc": "Phone > WebApps icons (#2148), written by data/fetch-phone-webapp-icons.py: one asset per web app (assets/webapp-icons/<pkg>.png), its source URL and a licence note. An app with no entry has no shipped asset (the page then needs the installed app's own icon).", "installed_only": INSTALLED_ONLY, "icons": icons},
              open(mf_path, "w"), indent=1, ensure_ascii=False)
    print(len(icons), "icons of", len(apps), "apps")

main()
