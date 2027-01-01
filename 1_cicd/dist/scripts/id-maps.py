# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/id-maps.py ───
#!/usr/bin/env python3
"""#2515 the maps of the two universal ID cards: real outlines, simplified and written into `maps` of libs:vcard's vcards.json.

Sources, both public: Natural Earth 1:50m admin-0 (public domain) and the IBGE municipalities of Sao Paulo state as published by
tbrugz/geodata-br (Sao Paulo city = id 3550308). Never edit `maps` by hand: run `python3 id-maps.py` from anywhere in the repo.
Each map is a list of layers in a 600 x 400 space: `d` an SVG path, `color` (empty = the card's accent) and `alpha` of its fill."""
import json, math, os, sys

sys.path.insert(0, os.path.dirname(os.path.realpath(__file__)))
from cloud_ci_fetch import ci_fetch   # #2443 the one way a CI file reads over HTTPS

NE = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/master/geojson/ne_50m_admin_0_countries.geojson"
IBGE = "https://raw.githubusercontent.com/tbrugz/geodata-br/master/geojson/geojs-35-mun.json"
CARD = os.path.join(os.path.dirname(os.path.realpath(__file__)), "../../../ab_cloud-libs-shared/libs/vcard/src/main/assets/vcards.json")
WHOLE = (0.0, 0.0, 600.0, 400.0)


def load(url):
    return json.loads(ci_fetch(url, timeout=120))


def rings(features):
    """The outer rings of the features' polygons."""
    for f in features:
        g = f["geometry"]
        for polygon in ([g["coordinates"]] if g["type"] == "Polygon" else g["coordinates"]):
            yield polygon[0]


def clip(ring, w, s, e, n):
    """Sutherland-Hodgman against the window."""
    for axis, limit, sign in ((0, w, 1), (0, e, -1), (1, s, 1), (1, n, -1)):
        out = []
        for i, p in enumerate(ring):
            q = ring[i - 1]
            pin, qin = sign * (p[axis] - limit) >= 0, sign * (q[axis] - limit) >= 0
            if pin != qin:
                t = (limit - q[axis]) / (p[axis] - q[axis])
                out.append([q[0] + t * (p[0] - q[0]), q[1] + t * (p[1] - q[1])])
            if pin:
                out.append(p)
        ring = out
    return ring


def simplify(points, tolerance):
    """Douglas-Peucker."""
    if len(points) < 3:
        return points
    (x1, y1), (x2, y2) = points[0], points[-1]
    length = math.hypot(x2 - x1, y2 - y1)
    far, at = 0.0, 0
    for i, (x, y) in enumerate(points[1:-1], 1):
        d = abs((x2 - x1) * (y1 - y) - (x1 - x) * (y2 - y1)) / length if length else math.hypot(x - x1, y - y1)
        if d > far:
            far, at = d, i
    if far <= tolerance:
        return [points[0], points[-1]]
    return simplify(points[:at + 1], tolerance)[:-1] + simplify(points[at:], tolerance)


def bounds(features):
    points = [p for r in rings(features) for p in r]
    return min(p[0] for p in points), min(p[1] for p in points), max(p[0] for p in points), max(p[1] for p in points)


def projection(window, box):
    """Equirectangular at the window's middle latitude, fitted into box (x, y, width, height) keeping the aspect."""
    w, s, e, n = window
    k = math.cos(math.radians((s + n) / 2))
    x, y, width, height = box
    scale = min(width / ((e - w) * k), height / (n - s))
    left, top = x + (width - (e - w) * k * scale) / 2, y + (height - (n - s) * scale) / 2
    return lambda p: (left + (p[0] - w) * k * scale, top + (n - p[1]) * scale)


def path(features, window, box=WHOLE, tolerance=0.6, smallest=2.0):
    project, out = projection(window, box), []
    for ring in rings(features):
        points = [project(p) for p in clip(ring, *window)]
        if len(points) < 4 or abs(sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(points, points[1:] + points[:1]))) / 2 < smallest:
            continue
        half = len(points) // 2   # a closed ring is two open lines, so its ends are not one point
        points = simplify(points[:half + 1], tolerance)[:-1] + simplify(points[half:], tolerance)
        out.append("M" + "L".join(f"{x:.1f},{y:.1f}" for x, y in points) + "Z")
    return "".join(out)


def layer(d, alpha, color=""):
    return {"d": d, "color": color, "alpha": alpha}


def maps(world, state):
    countries = world["features"]
    named = lambda *names: [f for f in countries if f["properties"]["ADMIN"] in names]
    continent = lambda name: [f for f in countries if f["properties"]["CONTINENT"] == name]
    city = [f for f in state["features"] if f["properties"]["id"] == "3550308"]
    assert named("Spain") and named("Germany") and named("Brazil") and city, "a source no longer holds an expected outline"
    europe, south = (-25.0, 34.0, 45.0, 71.5), (-82.0, -56.0, -34.0, 13.0)
    mainland, canary = (-9.6, 35.8, 4.5, 43.9), (-18.3, 27.5, -13.3, 29.5)
    return {
        "europe": [
            layer(path(continent("Europe") + named("Turkey"), europe), 0.12),
            layer(path(named("Spain"), europe, tolerance=0.4), 0.38, "#AA151B"),
            layer(path(named("Germany"), europe, tolerance=0.4), 0.30, "#444444"),
        ],
        "spain": [
            layer(path(named("Spain"), mainland, (50.0, 0.0, 550.0, 335.0), 0.7), 0.16),
            layer("M5,320h150v70h-150Z", 0.05),   # the Canary Islands' inset
            layer(path(named("Spain"), canary, (10.0, 325.0, 140.0, 60.0), 0.4, 0.5), 0.22),
        ],
        "south-america": [
            layer(path(continent("South America") + named("France"), south), 0.12),
            layer(path(named("Brazil"), south), 0.34),
        ],
        "sao-paulo": [layer(path(city, bounds(city), (20.0, 10.0, 560.0, 380.0), 0.5), 0.18)],
    }


def main():
    with open(CARD, encoding="utf-8") as f:
        doc = json.load(f)
    doc["maps"] = maps(load(NE), load(IBGE))
    with open(CARD, "w", encoding="utf-8") as f:
        f.write(json.dumps(doc, indent=1, ensure_ascii=False) + "\n")
    for name, layers in doc["maps"].items():
        print(name, [len(x["d"]) for x in layers])


if __name__ == "__main__":
    main()
